package de.vibecoded.mp3player.client.audio;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

/**
 * Context-aware OpenAL Soft EFX manager providing:
 * <ol>
 *   <li>Per-source zero-latency {@code AL_FILTER_BANDPASS} direct & send filters, and</li>
 *   <li>Three shared material-tuned {@code AL_EFFECT_EAXREVERB} acoustic chambers
 *       (Wood Timber Panel Cavity, Heavy Masonry Sub-Bass Chamber, Rigid Metal/Glass Barrier)
 *       using only 3 of OpenAL Soft's 64 global auxiliary effect slots regardless of how many
 *       speakers or boomboxes are active.</li>
 * </ol>
 *
 * <p>Automatically detects OpenAL context recreation (e.g. when changing Audio Device or
 * Directional Audio / HRTF in Minecraft's Sound Options) and transparently re-initializes handles.
 */
public final class OpenAlEfxManager {
	public static final int CHAMBER_NONE = -1;
	public static final int CHAMBER_WOOD = 0;
	public static final int CHAMBER_STONE = 1;
	public static final int CHAMBER_RIGID = 2;
	private static final int CHAMBER_COUNT = 3;

	private static long boundContext = 0L;
	private static boolean efxSupported = false;
	private static final int[] chamberEffects = new int[CHAMBER_COUNT];
	private static final int[] chamberSlots = new int[CHAMBER_COUNT];

	private OpenAlEfxManager() {
	}

	public static long currentContextIfEfxReady() {
		long ctx = ALC10.alcGetCurrentContext();
		if (ctx == 0L) {
			return 0L;
		}
		if (ctx != boundContext) {
			initializeForContext(ctx);
		}
		return efxSupported ? ctx : 0L;
	}

	private static void initializeForContext(long ctx) {
		boundContext = ctx;
		efxSupported = false;
		for (int i = 0; i < CHAMBER_COUNT; i++) {
			chamberEffects[i] = 0;
			chamberSlots[i] = 0;
		}

		long device = ALC10.alcGetContextsDevice(ctx);
		if (device == 0L || !ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
			return;
		}

		// Clear any stale OpenAL error flag before probing EFX
		AL10.alGetError();

		int testFilter = EXTEfx.alGenFilters();
		if (AL10.alGetError() != AL10.AL_NO_ERROR || testFilter == 0) {
			return;
		}
		EXTEfx.alFilteri(testFilter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_BANDPASS);
		boolean bandpassOk = (AL10.alGetError() == AL10.AL_NO_ERROR);
		EXTEfx.alDeleteFilters(testFilter);
		AL10.alGetError();
		if (!bandpassOk) {
			return;
		}

		efxSupported = true;

		// Build the 3 shared material resonance chambers (only 3 global Aux slots used total!)
		createChamber(CHAMBER_WOOD, OpenAlEfxManager::configureWoodChamber);
		createChamber(CHAMBER_STONE, OpenAlEfxManager::configureStoneChamber);
		createChamber(CHAMBER_RIGID, OpenAlEfxManager::configureRigidChamber);
	}

	@FunctionalInterface
	private interface EffectConfigurator {
		void configure(int effectId, boolean eax);
	}

	private static void createChamber(int index, EffectConfigurator configurator) {
		AL10.alGetError();
		int effect = EXTEfx.alGenEffects();
		if (AL10.alGetError() != AL10.AL_NO_ERROR || effect == 0) {
			return;
		}

		EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_EAXREVERB);
		boolean isEax = (AL10.alGetError() == AL10.AL_NO_ERROR);
		if (!isEax) {
			EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
			if (AL10.alGetError() != AL10.AL_NO_ERROR) {
				EXTEfx.alDeleteEffects(effect);
				AL10.alGetError();
				return;
			}
		}

		configurator.configure(effect, isEax);
		AL10.alGetError();

		int slot = EXTEfx.alGenAuxiliaryEffectSlots();
		if (AL10.alGetError() != AL10.AL_NO_ERROR || slot == 0) {
			EXTEfx.alDeleteEffects(effect);
			AL10.alGetError();
			return;
		}

		EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
		EXTEfx.alAuxiliaryEffectSlotf(slot, EXTEfx.AL_EFFECTSLOT_GAIN, 1.0f);
		EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_AUXILIARY_SEND_AUTO, AL10.AL_TRUE);
		if (AL10.alGetError() != AL10.AL_NO_ERROR) {
			EXTEfx.alDeleteAuxiliaryEffectSlots(slot);
			EXTEfx.alDeleteEffects(effect);
			AL10.alGetError();
			return;
		}

		chamberEffects[index] = effect;
		chamberSlots[index] = slot;
	}

	/**
	 * Chamber 0: Warm hollow wooden room / timber panel resonance.
	 */
	private static void configureWoodChamber(int effect, boolean eax) {
		if (eax) {
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DENSITY, 0.72f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DIFFUSION, 0.85f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAIN, 0.65f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINHF, 0.18f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINLF, 1.00f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_TIME, 0.44f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_HFRATIO, 0.24f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_LFRATIO, 1.18f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LFREFERENCE, 260.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_HFREFERENCE, 2200.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_GAIN, 0.95f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_DELAY, 0.007f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_GAIN, 0.70f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_DELAY, 0.014f);
		} else {
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, 0.72f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, 0.85f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.60f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, 0.18f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, 0.44f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_HFRATIO, 0.24f);
		}
	}

	/**
	 * Chamber 1: Heavy stone / concrete masonry sub-bass structural rumble.
	 */
	private static void configureStoneChamber(int effect, boolean eax) {
		if (eax) {
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DENSITY, 1.00f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DIFFUSION, 0.95f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAIN, 0.72f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINHF, 0.04f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINLF, 1.00f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_TIME, 0.82f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_HFRATIO, 0.14f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_LFRATIO, 1.45f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LFREFERENCE, 130.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_HFREFERENCE, 1800.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_GAIN, 0.55f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_DELAY, 0.012f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_GAIN, 0.90f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_DELAY, 0.022f);
		} else {
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, 1.00f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, 0.95f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.65f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, 0.04f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, 0.82f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_HFRATIO, 0.14f);
		}
	}

	/**
	 * Chamber 2: Rigid metal / glass pane early-reflection shimmer with rolled-off bass.
	 */
	private static void configureRigidChamber(int effect, boolean eax) {
		if (eax) {
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DENSITY, 0.42f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DIFFUSION, 0.65f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAIN, 0.58f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINHF, 0.52f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINLF, 0.22f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_TIME, 0.46f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_HFRATIO, 0.74f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_LFRATIO, 0.38f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LFREFERENCE, 280.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_HFREFERENCE, 3200.0f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_GAIN, 1.25f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_DELAY, 0.004f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_GAIN, 0.50f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_DELAY, 0.010f);
		} else {
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, 0.42f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, 0.65f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.52f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, 0.52f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, 0.46f);
			EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_HFRATIO, 0.74f);
		}
	}

	public static int createBandpassFilter() {
		if (currentContextIfEfxReady() == 0L) {
			return 0;
		}
		AL10.alGetError();
		int filter = EXTEfx.alGenFilters();
		if (AL10.alGetError() != AL10.AL_NO_ERROR || filter == 0) {
			return 0;
		}
		EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_BANDPASS);
		if (AL10.alGetError() != AL10.AL_NO_ERROR) {
			EXTEfx.alDeleteFilters(filter);
			AL10.alGetError();
			return 0;
		}
		EXTEfx.alFilterf(filter, EXTEfx.AL_BANDPASS_GAIN, 1.0f);
		EXTEfx.alFilterf(filter, EXTEfx.AL_BANDPASS_GAINLF, 1.0f);
		EXTEfx.alFilterf(filter, EXTEfx.AL_BANDPASS_GAINHF, 1.0f);
		AL10.alGetError();
		return filter;
	}

	public static void configureSourceSpatialEfx(int sourceId, boolean positional3D) {
		if (sourceId == 0 || currentContextIfEfxReady() == 0L) {
			return;
		}
		AL10.alSourcef(sourceId, EXTEfx.AL_ROOM_ROLLOFF_FACTOR, positional3D ? 1.0f : 0.0f);
		AL10.alSourcef(sourceId, EXTEfx.AL_AIR_ABSORPTION_FACTOR, positional3D ? 1.5f : 0.0f);
		AL10.alGetError();
	}

	public static void applySourceFilters(
			int sourceId,
			int directFilterId,
			int sendFilterId,
			float directGainLf,
			float directGainHf,
			int chamberIndex,
			float reverbSendGain
	) {
		if (sourceId == 0 || currentContextIfEfxReady() == 0L) {
			return;
		}

		if (directFilterId != 0) {
			EXTEfx.alFilterf(directFilterId, EXTEfx.AL_BANDPASS_GAIN, 1.0f);
			EXTEfx.alFilterf(directFilterId, EXTEfx.AL_BANDPASS_GAINLF, clamp01(directGainLf));
			EXTEfx.alFilterf(directFilterId, EXTEfx.AL_BANDPASS_GAINHF, clamp01(directGainHf));
			AL10.alSourcei(sourceId, EXTEfx.AL_DIRECT_FILTER, directFilterId);
		}

		int slotId = (chamberIndex >= 0 && chamberIndex < CHAMBER_COUNT) ? chamberSlots[chamberIndex] : 0;
		if (slotId != 0 && sendFilterId != 0 && reverbSendGain > 0.003f) {
			EXTEfx.alFilterf(sendFilterId, EXTEfx.AL_BANDPASS_GAIN, clamp01(reverbSendGain));
			EXTEfx.alFilterf(sendFilterId, EXTEfx.AL_BANDPASS_GAINLF, clamp01(directGainLf));
			EXTEfx.alFilterf(sendFilterId, EXTEfx.AL_BANDPASS_GAINHF, clamp01(Math.max(0.05f, directGainHf * 1.4f)));
			AL11.alSource3i(sourceId, EXTEfx.AL_AUXILIARY_SEND_FILTER, slotId, 0, sendFilterId);
		} else {
			AL11.alSource3i(sourceId, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
		}
		AL10.alGetError();
	}

	public static void clearAndDeleteSourceFilters(
			int sourceId,
			long filterBoundContext,
			int directFilterId,
			int sendFilterId
	) {
		long currentCtx = ALC10.alcGetCurrentContext();
		if (currentCtx == 0L || currentCtx != filterBoundContext || !efxSupported) {
			return;
		}
		if (sourceId != 0) {
			AL10.alSourcei(sourceId, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
			AL11.alSource3i(sourceId, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
		}
		if (directFilterId != 0) {
			EXTEfx.alDeleteFilters(directFilterId);
		}
		if (sendFilterId != 0) {
			EXTEfx.alDeleteFilters(sendFilterId);
		}
		AL10.alGetError();
	}

	private static float clamp01(float v) {
		if (Float.isNaN(v)) {
			return 1.0f;
		}
		return Math.max(0.0f, Math.min(1.0f, v));
	}
}
