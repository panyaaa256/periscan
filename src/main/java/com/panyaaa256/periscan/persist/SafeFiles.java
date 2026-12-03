package com.panyaaa256.periscan.persist;

import com.panyaaa256.periscan.PeriScan;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The file operations PeriScan's data and config files need: replacing or
 * creating a file without ever leaving it half written, and setting aside a
 * file that cannot be read. They throw instead of logging, because what to
 * say (and whether saving may go on) differs per file.
 */
public final class SafeFiles {
	private SafeFiles() {
	}

	/**
	 * Writes the text to a temporary file that then replaces the file, so a
	 * crash mid-write cannot leave a truncated file (which the next read would
	 * move aside). Creates the parent folder if needed.
	 */
	public static void writeAtomically(Path file, String content) throws IOException {
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.createDirectories(file.getParent());
		Files.writeString(temp, content);
		try {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * Creates the file with the text unless it exists, never leaving it half
	 * written and never replacing a file that appeared meanwhile: the text is
	 * written to a temporary file, which is then linked to the file's name (an
	 * atomic step that fails if the name is taken). Where links are not
	 * supported, the temporary file is moved without replacing instead.
	 *
	 * @return false if the file already existed (it is left as it is)
	 */
	public static boolean createAtomically(Path file, String content) throws IOException {
		if (Files.exists(file)) {
			return false;
		}
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.createDirectories(file.getParent());
		Files.writeString(temp, content);
		try {
			try {
				Files.createLink(file, temp);
			} catch (FileAlreadyExistsException e) {
				return false;
			} catch (UnsupportedOperationException | IOException e) {
				// No links on this file system; moving without replacing still
				// never overwrites, though the check and the move are two steps.
				Files.move(temp, file);
			}
			return true;
		} catch (FileAlreadyExistsException e) {
			return false;
		} finally {
			// The result stands even if the leftover temporary file cannot be removed.
			try {
				Files.deleteIfExists(temp);
			} catch (IOException e) {
				PeriScan.LOGGER.warn("PeriScan: could not delete {}: {}", temp, e.toString());
			}
		}
	}

	/**
	 * Moves an unreadable file to {@code <name>.broken}, replacing an older
	 * one, so the next save does not overwrite what the user may want to repair.
	 *
	 * @return the path it was moved to
	 */
	public static Path moveAsideAsBroken(Path file) throws IOException {
		Path backup = file.resolveSibling(file.getFileName() + ".broken");
		Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
		return backup;
	}
}
