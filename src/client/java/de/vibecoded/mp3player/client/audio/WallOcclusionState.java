package de.vibecoded.mp3player.client.audio;

/**
 * Target acoustic transfer function snapshot for a 3D world-positioned audio channel,
 * combining broadband transmission gain, 4th-order (-24 dB/oct) low-pass cutoff & resonance,
 * 2nd-order high-pass cutoff, material formant resonance/absorption EQ, and OpenAL EFX parameters.
 */
public record WallOcclusionState(
		float gainMultiplier,
		float lowpassCutoffHz,
		float lowpassQ,
		float highpassCutoffHz,
		float formantFreqHz,
		float formantGainDb,
		float formantQ,
		float directGainLf,
		float directGainHf,
		int reverbChamber,
		float reverbSendGain
) {
	public static final WallOcclusionState CLEAR_AIR = new WallOcclusionState(
			1.00f,
			20000.0f,
			0.707f,
			24.0f,
			500.0f,
			0.0f,
			0.707f,
			1.00f,
			1.00f,
			OpenAlEfxManager.CHAMBER_NONE,
			0.00f
	);

	public boolean isEssentiallyClear() {
		return gainMultiplier >= 0.985f
				&& lowpassCutoffHz >= 18800.0f
				&& highpassCutoffHz <= 28.0f
				&& Math.abs(formantGainDb) <= 0.12f
				&& reverbSendGain <= 0.005f;
	}
}
