package com.panyaaa256.periscan.entrypoint;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.command.DormantScanNotice;
import com.panyaaa256.periscan.command.PeriCommand;
import com.panyaaa256.periscan.command.PeriKeybinds;
import com.panyaaa256.periscan.command.ScreenScheduler;
import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.network.ServerPeriScan;
import com.panyaaa256.periscan.network.ServerProfiles;
import com.panyaaa256.periscan.persist.ProfileStore;
import com.panyaaa256.periscan.render.HighlightRenderer;
import com.panyaaa256.periscan.scan.ScanManager;
import net.fabricmc.api.ClientModInitializer;

/** Puts the client's parts together. */
public class PeriScanClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		if (!PeriScanConfig.yaclLoaded()) {
			PeriScan.LOGGER.warn("PeriScan: YetAnotherConfigLib is not installed; the default config is used and cannot be changed");
		} else if (PeriScanConfig.load()) {
			PeriScan.LOGGER.warn("PeriScan: the config file had invalid values; they were reset to the nearest allowed ones");
		}
		PeriCommand.register();
		PeriKeybinds.register();
		ScanManager.INSTANCE.init();
		HighlightRenderer.init();
		ProfileStore.init();
		ServerPeriScan.init();
		ServerProfiles.init();
		// After ProfileStore, which reads the profiles of the world joined.
		DormantScanNotice.init();
		ScreenScheduler.init();
	}
}
