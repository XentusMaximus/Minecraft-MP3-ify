package de.vibecoded.mp3player.client.audio;

/**
 * Per-channel real-time 4-stage Direct Form II Transposed (DF2T) Biquad acoustic wall filter:
 * <ol>
 *   <li>Stage 1 &amp; 2: Cascaded 4th-order (-24 dB/octave) low-pass filter with material-dependent Q
 *       (overdamped for porous wool, warm resonant knee for hollow wood, deep sub-bass focus for stone).</li>
 *   <li>Stage 3: 2nd-order (+12 dB/octave) high-pass filter (rolls off sub-bass through rigid window glass
 *       and thin sheet metal while preserving deep bass rumble through wood and masonry).</li>
 *   <li>Stage 4: RBJ Peaking/Notch Formant EQ modeling physical wall panel resonance or porous absorption
 *       (e.g. +6.5 dB @ 255 Hz timber resonance, -7.5 dB @ 820 Hz wool mid-scoop, +6 dB @ 92 Hz stone sub-throb,
 *       +5.5 dB @ 1360 Hz glass-pane coincidence ring, +7 dB @ 760 Hz metallic resonance).</li>
 * </ol>
 *
 * <p>Interpolates filter parameters smoothly in 64-sample (~1.3 ms) sub-blocks to eliminate zipper noise
 * and clicks during rapid doorway/wall transitions, and uses zero heap allocations during steady streaming.
 */
public final class WallAcousticDspFilter {
	private static final int CONTROL_SUBBLOCK_SAMPLES = 64;
	private static final float SUBBLOCK_SMOOTH_ALPHA = 0.16f;

	// Target parameters (updated from WallOcclusionAnalyzer on client ticks)
	private float targetLowpassHz = 20000.0f;
	private float targetLowpassQ = 0.707f;
	private float targetHighpassHz = 24.0f;
	private float targetFormantHz = 500.0f;
	private float targetFormantGainDb = 0.0f;
	private float targetFormantQ = 0.707f;

	// Smoothed instantaneous parameters
	private float curLowpassHz = 20000.0f;
	private float curLowpassQ = 0.707f;
	private float curHighpassHz = 24.0f;
	private float curFormantHz = 500.0f;
	private float curFormantGainDb = 0.0f;
	private float curFormantQ = 0.707f;
	private boolean initialized = false;

	// 4 cascaded DF2T biquad stages
	private final BiquadDf2t lpfStage1 = new BiquadDf2t();
	private final BiquadDf2t lpfStage2 = new BiquadDf2t();
	private final BiquadDf2t hpfStage = new BiquadDf2t();
	private final BiquadDf2t formantStage = new BiquadDf2t();

	private short[] scratchOutput = new short[0];

	public void setTargetState(WallOcclusionState state) {
		if (state == null) {
			state = WallOcclusionState.CLEAR_AIR;
		}
		this.targetLowpassHz = clamp(state.lowpassCutoffHz(), 95.0f, 20000.0f);
		this.targetLowpassQ = clamp(state.lowpassQ(), 0.45f, 1.80f);
		this.targetHighpassHz = clamp(state.highpassCutoffHz(), 20.0f, 450.0f);
		this.targetFormantHz = clamp(state.formantFreqHz(), 60.0f, 4500.0f);
		this.targetFormantGainDb = clamp(state.formantGainDb(), -12.0f, 10.0f);
		this.targetFormantQ = clamp(state.formantQ(), 0.45f, 3.20f);

		if (!initialized) {
			snapToTarget();
			initialized = true;
		}
	}

	public void snapToTarget() {
		this.curLowpassHz = this.targetLowpassHz;
		this.curLowpassQ = this.targetLowpassQ;
		this.curHighpassHz = this.targetHighpassHz;
		this.curFormantHz = this.targetFormantHz;
		this.curFormantGainDb = this.targetFormantGainDb;
		this.curFormantQ = this.targetFormantQ;
		this.initialized = true;
	}

	public void resetHistory() {
		lpfStage1.resetState();
		lpfStage2.resetState();
		hpfStage.resetState();
		formantStage.resetState();
	}

	/**
	 * Filters mono 16-bit PCM samples into an internal reusable buffer without mutating {@code inputMono}.
	 */
	public short[] filterMono(short[] inputMono, int sampleRate) {
		if (inputMono == null || inputMono.length == 0 || sampleRate <= 8000) {
			return inputMono;
		}

		// Fast bit-exact bypass when both current and target states are completely clear open-air
		if (isOpenAirBypass()) {
			resetHistory();
			curLowpassHz = targetLowpassHz;
			curLowpassQ = targetLowpassQ;
			curHighpassHz = targetHighpassHz;
			curFormantHz = targetFormantHz;
			curFormantGainDb = targetFormantGainDb;
			curFormantQ = targetFormantQ;
			return inputMono;
		}

		int len = inputMono.length;
		if (scratchOutput.length != len) {
			scratchOutput = new short[len];
		}
		short[] out = scratchOutput;
		float nyquistSafeMax = Math.min(20000.0f, sampleRate * 0.44f);

		int idx = 0;
		while (idx < len) {
			int end = Math.min(len, idx + CONTROL_SUBBLOCK_SAMPLES);

			// Smoothly interpolate parameters in log-frequency / linear-dB space
			curLowpassHz = expLerp(curLowpassHz, Math.min(targetLowpassHz, nyquistSafeMax), SUBBLOCK_SMOOTH_ALPHA);
			curLowpassQ = lerp(curLowpassQ, targetLowpassQ, SUBBLOCK_SMOOTH_ALPHA);
			curHighpassHz = expLerp(curHighpassHz, Math.min(targetHighpassHz, nyquistSafeMax * 0.5f), SUBBLOCK_SMOOTH_ALPHA);
			curFormantHz = expLerp(curFormantHz, Math.min(targetFormantHz, nyquistSafeMax * 0.85f), SUBBLOCK_SMOOTH_ALPHA);
			curFormantGainDb = lerp(curFormantGainDb, targetFormantGainDb, SUBBLOCK_SMOOTH_ALPHA);
			curFormantQ = lerp(curFormantQ, targetFormantQ, SUBBLOCK_SMOOTH_ALPHA);

			// Recompute 4th-order cascaded LPF (stage 1 uses gentle 0.62*Q foundation, stage 2 shapes the knee Q)
			float lpFreq = clamp(curLowpassHz, 90.0f, nyquistSafeMax);
			if (lpFreq >= nyquistSafeMax * 0.97f) {
				lpfStage1.setIdentity();
				lpfStage2.setIdentity();
			} else {
				float q1 = clamp(curLowpassQ * 0.72f, 0.48f, 1.15f);
				float q2 = clamp(curLowpassQ * 1.05f, 0.50f, 1.85f);
				lpfStage1.configureLowPass(sampleRate, lpFreq, q1);
				lpfStage2.configureLowPass(sampleRate, lpFreq, q2);
			}

			if (curHighpassHz <= 27.0f) {
				hpfStage.setIdentity();
			} else {
				hpfStage.configureHighPass(sampleRate, curHighpassHz, 0.707f);
			}

			if (Math.abs(curFormantGainDb) <= 0.08f) {
				formantStage.setIdentity();
			} else {
				formantStage.configurePeakingEq(sampleRate, curFormantHz, curFormantQ, curFormantGainDb);
			}

			for (int i = idx; i < end; i++) {
				double s = inputMono[i];
				s = lpfStage1.process(s);
				s = lpfStage2.process(s);
				s = hpfStage.process(s);
				s = formantStage.process(s);
				out[i] = softClipToShort(s);
			}
			idx = end;
		}

		return out;
	}

	private boolean isOpenAirBypass() {
		return curLowpassHz >= 18700.0f && targetLowpassHz >= 18700.0f
				&& curHighpassHz <= 27.5f && targetHighpassHz <= 27.5f
				&& Math.abs(curFormantGainDb) <= 0.10f && Math.abs(targetFormantGainDb) <= 0.10f;
	}

	private static short softClipToShort(double sample) {
		// Linear up to ±27000 (~82% full scale), smooth cubic soft-knee saturation to ±32760
		if (sample > 27000.0) {
			double excess = (sample - 27000.0) / 11520.0;
			double compressed = excess / (1.0 + Math.abs(excess));
			return (short) Math.min(32767.0, Math.round(27000.0 + compressed * 5760.0));
		}
		if (sample < -27000.0) {
			double excess = (sample + 27000.0) / 11520.0;
			double compressed = excess / (1.0 + Math.abs(excess));
			return (short) Math.max(-32768.0, Math.round(-27000.0 + compressed * 5760.0));
		}
		return (short) Math.round(sample);
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	private static float expLerp(float a, float b, float t) {
		if (a <= 1.0f || b <= 1.0f) {
			return lerp(a, b, t);
		}
		return (float) (a * Math.pow(b / a, t));
	}

	private static float clamp(float val, float min, float max) {
		if (Float.isNaN(val)) {
			return min;
		}
		return Math.max(min, Math.min(max, val));
	}

	/**
	 * Direct Form II Transposed (DF2T) Biquad filter stage (Robert Bristow-Johnson Audio EQ Cookbook).
	 */
	private static final class BiquadDf2t {
		private double b0 = 1.0;
		private double b1 = 0.0;
		private double b2 = 0.0;
		private double a1 = 0.0;
		private double a2 = 0.0;
		private double s1 = 0.0;
		private double s2 = 0.0;

		void resetState() {
			s1 = 0.0;
			s2 = 0.0;
		}

		void setIdentity() {
			b0 = 1.0;
			b1 = 0.0;
			b2 = 0.0;
			a1 = 0.0;
			a2 = 0.0;
		}

		void configureLowPass(int sampleRate, float cutoffHz, float q) {
			double w0 = (2.0 * Math.PI * cutoffHz) / sampleRate;
			double cosW0 = Math.cos(w0);
			double sinW0 = Math.sin(w0);
			double alpha = sinW0 / (2.0 * q);

			double invA0 = 1.0 / (1.0 + alpha);
			double oneMinusCos = 1.0 - cosW0;
			this.b1 = oneMinusCos * invA0;
			this.b0 = 0.5 * this.b1;
			this.b2 = this.b0;
			this.a1 = (-2.0 * cosW0) * invA0;
			this.a2 = (1.0 - alpha) * invA0;
		}

		void configureHighPass(int sampleRate, float cutoffHz, float q) {
			double w0 = (2.0 * Math.PI * cutoffHz) / sampleRate;
			double cosW0 = Math.cos(w0);
			double sinW0 = Math.sin(w0);
			double alpha = sinW0 / (2.0 * q);

			double invA0 = 1.0 / (1.0 + alpha);
			double onePlusCos = 1.0 + cosW0;
			this.b1 = -onePlusCos * invA0;
			this.b0 = 0.5 * onePlusCos * invA0;
			this.b2 = this.b0;
			this.a1 = (-2.0 * cosW0) * invA0;
			this.a2 = (1.0 - alpha) * invA0;
		}

		void configurePeakingEq(int sampleRate, float centerHz, float q, float gainDb) {
			double amp = Math.pow(10.0, gainDb / 40.0);
			double w0 = (2.0 * Math.PI * centerHz) / sampleRate;
			double cosW0 = Math.cos(w0);
			double sinW0 = Math.sin(w0);
			double alpha = sinW0 / (2.0 * q);

			double alphaMulA = alpha * amp;
			double alphaDivA = alpha / amp;
			double invA0 = 1.0 / (1.0 + alphaDivA);

			this.b0 = (1.0 + alphaMulA) * invA0;
			this.b1 = (-2.0 * cosW0) * invA0;
			this.b2 = (1.0 - alphaMulA) * invA0;
			this.a1 = this.b1;
			this.a2 = (1.0 - alphaDivA) * invA0;
		}

		double process(double x) {
			double y = b0 * x + s1;
			s1 = b1 * x - a1 * y + s2;
			s2 = b2 * x - a2 * y;
			// Prevent denormals during silence
			if (Math.abs(s1) < 1.0e-18) {
				s1 = 0.0;
			}
			if (Math.abs(s2) < 1.0e-18) {
				s2 = 0.0;
			}
			return y;
		}
	}
}
