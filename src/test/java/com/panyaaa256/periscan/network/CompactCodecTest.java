package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactCodecTest {
	// In some versions loading ChunkPos touches the registries, so Minecraft must be booted first.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static FriendlyByteBuf buf() {
		return new FriendlyByteBuf(Unpooled.buffer());
	}

	/** The chunks without duplicates, sorted by X, then Z, as readChunks gives them. */
	private static long[] chunkSet(long... chunkKeys) {
		return Arrays.stream(chunkKeys).distinct().boxed()
				.sorted(Comparator.<Long>comparingInt(ChunkPos::getX).thenComparingInt(ChunkPos::getZ))
				.mapToLong(Long::longValue).toArray();
	}

	/** The blocks sorted by Y, then Z, then X, as readPositions gives them. */
	private static long[] sortedBlocks(long... positions) {
		return Arrays.stream(positions).boxed()
				.sorted(Comparator.<Long>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ)
						.thenComparingInt(BlockPos::getX))
				.mapToLong(Long::longValue).toArray();
	}

	private static long[] chunkRoundTrip(long[] chunkKeys) {
		FriendlyByteBuf buf = buf();
		CompactCodec.writeChunks(buf, chunkKeys);
		long[] decoded = CompactCodec.readChunks(buf);
		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		return decoded;
	}

	@Test
	void chunkListsComeBackAsSortedSets() {
		long[] chunks = {
				ChunkPosCompat.chunkKey(3, 5), ChunkPosCompat.chunkKey(-1, -2), ChunkPosCompat.chunkKey(3, 4),
				ChunkPosCompat.chunkKey(3, 5), ChunkPosCompat.chunkKey(3, 7), ChunkPosCompat.chunkKey(-1, -1),
				ChunkPosCompat.chunkKey(0, Integer.MAX_VALUE), ChunkPosCompat.chunkKey(0, Integer.MIN_VALUE),
				ChunkPosCompat.chunkKey(Integer.MAX_VALUE, -7), ChunkPosCompat.chunkKey(Integer.MIN_VALUE, 0),
				Long.MAX_VALUE, Long.MIN_VALUE, 1L, -2L};
		assertArrayEquals(chunkSet(chunks), chunkRoundTrip(chunks));
		assertArrayEquals(new long[0], chunkRoundTrip(new long[0]));

		Random random = new Random(5);
		long[] scattered = new long[3000];
		for (int i = 0; i < scattered.length; i++) {
			scattered[i] = ChunkPosCompat.chunkKey(random.nextInt(60) - 30, random.nextInt(60) - 30);
		}
		assertArrayEquals(chunkSet(scattered), chunkRoundTrip(scattered));
	}

	@Test
	void aRegionOfChunksTakesAFewBytesAColumn() {
		// 512 by 512 chunks, in no particular order.
		LongLinkedOpenHashSet region = new LongLinkedOpenHashSet();
		for (int x = -256; x < 256; x++) {
			for (int z = 300; z < 812; z++) {
				region.add(ChunkPosCompat.chunkKey(x, z));
			}
		}
		long[] chunks = region.toLongArray();
		FriendlyByteBuf buf = buf();
		CompactCodec.writeChunks(buf, chunks);
		assertTrue(buf.readableBytes() <= 512 * 5 + 3, buf.readableBytes() + " bytes");
		long[] decoded = CompactCodec.readChunks(buf);
		assertEquals(512 * 512, decoded.length);
		assertArrayEquals(chunkSet(chunks), decoded);
	}

	@Test
	void aChunkListLongerThanAnyRegionIsRefused() {
		FriendlyByteBuf buf = buf();
		buf.writeVarInt(2);
		for (int i = 0; i < 2; i++) {
			CompactCodec.writeSigned(buf, 1);
			CompactCodec.writeSigned(buf, 0);
			buf.writeVarInt(CompactCodec.MAX_CHUNKS / 2); // a run of half the limit and one
		}
		assertThrows(DecoderException.class, () -> CompactCodec.readChunks(buf));

		FriendlyByteBuf truncated = buf();
		truncated.writeVarInt(1000);
		assertThrows(DecoderException.class, () -> CompactCodec.readChunks(truncated));
	}

	@Test
	void aCountTheBytesLeftCannotHoldIsRefused() {
		FriendlyByteBuf fits = buf();
		fits.writeVarInt(3);
		fits.writeBytes(new byte[6]);
		assertEquals(3, CompactCodec.readCount(fits, 2, "entries"));

		FriendlyByteBuf tooMany = buf();
		tooMany.writeVarInt(4);
		tooMany.writeBytes(new byte[6]);
		assertThrows(DecoderException.class, () -> CompactCodec.readCount(tooMany, 2, "entries"));

		FriendlyByteBuf negative = buf();
		negative.writeVarInt(-1);
		assertThrows(DecoderException.class, () -> CompactCodec.readCount(negative, 1, "entries"));
	}

	@Test
	void blocksOfAChunkComeBackSorted() {
		for (int[] chunk : new int[][] {{0, 0}, {-3, 7}, {1875000, -1875000}}) {
			int originX = chunk[0] << 4;
			int originZ = chunk[1] << 4;
			Random random = new Random(chunk[0]);
			LongArrayList blocks = new LongArrayList();
			blocks.add(BlockPos.asLong(originX, -2048, originZ));
			blocks.add(BlockPos.asLong(originX + 15, 2047, originZ + 15));
			blocks.add(BlockPos.asLong(originX + 15, 2047, originZ + 15)); // twice
			for (int i = 0; i < 500; i++) {
				blocks.add(BlockPos.asLong(originX + random.nextInt(16), random.nextInt(400) - 64, originZ + random.nextInt(16)));
			}
			FriendlyByteBuf buf = buf();
			CompactCodec.writePositions(buf, chunk[0], chunk[1], blocks.toLongArray());
			long[] decoded = CompactCodec.readPositions(buf, chunk[0], chunk[1]);
			assertEquals(0, buf.readableBytes(), "bytes left after decoding");
			assertArrayEquals(sortedBlocks(blocks.toLongArray()), decoded);
		}
	}

	@Test
	void blocksSideBySideTakeAByteEach() {
		// A whole layer and a column of the chunk (-2, 5).
		LongArrayList blocks = new LongArrayList();
		for (int z = 80; z < 96; z++) {
			for (int x = -32; x < -16; x++) {
				blocks.add(BlockPos.asLong(x, 12, z));
			}
		}
		for (int y = 13; y < 77; y++) {
			blocks.add(BlockPos.asLong(-20, y, 90));
		}
		FriendlyByteBuf buf = buf();
		CompactCodec.writePositions(buf, -2, 5, blocks.toLongArray());
		// The count (2 bytes), the first block (3) and a step each, of up to 256 for the column (2).
		assertTrue(buf.readableBytes() <= 2 + 3 + 255 + 2 * 64, buf.readableBytes() + " bytes");
		assertArrayEquals(sortedBlocks(blocks.toLongArray()), CompactCodec.readPositions(buf, -2, 5));
	}

	@Test
	void aBlockOutsideTheChunkIsRefused() {
		FriendlyByteBuf buf = buf();
		long[] blocks = {BlockPos.asLong(16, 0, 0)};
		assertThrows(IllegalArgumentException.class, () -> CompactCodec.writePositions(buf, 0, 0, blocks));
	}

	@Test
	void moreBlocksThanBytesAreRefused() {
		FriendlyByteBuf buf = buf();
		buf.writeVarInt(100);
		buf.writeByte(0);
		assertThrows(DecoderException.class, () -> CompactCodec.readPositions(buf, 0, 0));
	}

	@Test
	void signedNumbersSurvive() {
		FriendlyByteBuf buf = buf();
		int[] values = {0, 1, -1, 63, -64, 1875000, -1875000, Integer.MAX_VALUE, Integer.MIN_VALUE};
		for (int value : values) {
			CompactCodec.writeSigned(buf, value);
		}
		for (int value : values) {
			assertEquals(value, CompactCodec.readSigned(buf));
		}
		FriendlyByteBuf small = buf();
		CompactCodec.writeSigned(small, -64);
		assertEquals(1, small.readableBytes());
	}
}
