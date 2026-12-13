package de.vibecoded.mp3player.client.audio;

import de.vibecoded.mp3player.Mp3PlayerMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Real-time 3D voxel raycaster and Fresnel doorway-diffraction acoustic analyzer.
 *
 * <p>Traces exact 3D block intersections (including partial {@link VoxelShape}s such as open vs closed
 * doors, trapdoors, glass window panes, slabs, and stairs) between any 3D sound emitter and the local
 * listener camera, synthesizes material-specific transmission transfer functions, and evaluates bent-ray
 * diffraction around open doorways and corners.
 */
public final class WallOcclusionAnalyzer {
	private static final WallMaterialProfile[] MATERIALS = WallMaterialProfile.values();
	private static final int MATERIAL_COUNT = MATERIALS.length;
	private static final int MAX_DDA_STEPS = 192;

	private WallOcclusionAnalyzer() {
	}

	public static WallOcclusionState analyze(
			Minecraft client,
			double srcX,
			double srcY,
			double srcZ,
			BlockPos emitterBlockPos
	) {
		if (client == null || client.level == null || client.player == null) {
			return WallOcclusionState.CLEAR_AIR;
		}
		Level level = client.level;

		Camera camera = (client.gameRenderer != null) ? client.gameRenderer.mainCamera() : null;
		Vec3 listenerPos = (camera != null && camera.isInitialized())
				? camera.position()
				: client.player.getEyePosition();

		double originX = srcX;
		double originY = srcY;
		double originZ = srcZ;
		float rearSpeakerShadeDb = 0.0f;
		float rearSpeakerCutoffCap = 20000.0f;

		// Offset directional Speaker / Boombox ray origin to its front speaker grille when unobstructed,
		// so flush wall-mounted speakers radiate cleanly into the room without clipping adjacent wall blocks.
		if (emitterBlockPos != null && level.hasChunk(emitterBlockPos.getX() >> 4, emitterBlockPos.getZ() >> 4)) {
			BlockState emitterState = level.getBlockState(emitterBlockPos);
			if (emitterState.hasProperty(HorizontalDirectionalBlock.FACING)) {
				Direction facing = emitterState.getValue(HorizontalDirectionalBlock.FACING);
				BlockPos frontPos = emitterBlockPos.relative(facing);
				boolean frontBlocked = level.hasChunk(frontPos.getX() >> 4, frontPos.getZ() >> 4)
						&& level.getBlockState(frontPos).isCollisionShapeFullBlock(level, frontPos);
				if (!frontBlocked) {
					originX = emitterBlockPos.getX() + 0.5 + facing.getStepX() * 0.51;
					originY = emitterBlockPos.getY() + 0.5 + facing.getStepY() * 0.51;
					originZ = emitterBlockPos.getZ() + 0.5 + facing.getStepZ() * 0.51;
				}

				// Mild cardioid cabinet back-baffle shading when standing directly behind a Speaker cabinet
				if (emitterState.is(Mp3PlayerMod.SPEAKER_BLOCK)) {
					double toLx = listenerPos.x - (emitterBlockPos.getX() + 0.5);
					double toLy = listenerPos.y - (emitterBlockPos.getY() + 0.5);
					double toLz = listenerPos.z - (emitterBlockPos.getZ() + 0.5);
					double toLen = Math.sqrt(toLx * toLx + toLy * toLy + toLz * toLz);
					if (toLen > 0.35) {
						double cos = (toLx * facing.getStepX() + toLy * facing.getStepY() + toLz * facing.getStepZ()) / toLen;
						if (cos < -0.20) {
							float backRatio = (float) Math.min(1.0, (-cos - 0.20) / 0.80);
							rearSpeakerShadeDb = 2.4f * backRatio;
							rearSpeakerCutoffCap = 20000.0f - 15200.0f * backRatio; // down to ~4800 Hz directly behind cabinet
						}
					}
				}
			}
		}

		Vec3 sourcePos = new Vec3(originX, originY, originZ);
		double totalDist = sourcePos.distanceTo(listenerPos);
		if (totalDist < 0.12) {
			return applyCameraSubmersionIfNeeded(camera, WallOcclusionState.CLEAR_AIR);
		}

		float[] directThickness = new float[MATERIAL_COUNT];
		BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
		traceRaySegment(level, sourcePos, listenerPos, emitterBlockPos, directThickness, mutablePos);

		PathEvaluation directEval = evaluateMaterialPath(directThickness, 0.0f, 20000.0f);

		// If direct line-of-sight is occluded, probe 10 bent-ray diffraction paths around nearby doorways/windows/corners
		WallOcclusionState combinedState;
		if (directEval.totalLossDb > 1.8f && totalDist >= 1.2 && totalDist <= 84.0) {
			PathEvaluation bestDiffracted = probeBestDiffractionPath(
					level, sourcePos, listenerPos, totalDist, emitterBlockPos, directEval.totalLossDb, mutablePos
			);
			combinedState = combineDirectAndDiffracted(directEval, bestDiffracted);
		} else {
			combinedState = directEval.toState();
		}

		// Apply subtle rear-cabinet directivity if applicable
		if (rearSpeakerShadeDb > 0.05f) {
			float rearGain = (float) Math.pow(10.0, -rearSpeakerShadeDb / 20.0);
			combinedState = new WallOcclusionState(
					combinedState.gainMultiplier() * rearGain,
					Math.min(combinedState.lowpassCutoffHz(), rearSpeakerCutoffCap),
					combinedState.lowpassQ(),
					combinedState.highpassCutoffHz(),
					combinedState.formantFreqHz(),
					combinedState.formantGainDb(),
					combinedState.formantQ(),
					combinedState.directGainLf(),
					Math.min(combinedState.directGainHf(), 0.55f + 0.45f * (rearSpeakerCutoffCap / 20000.0f)),
					combinedState.reverbChamber(),
					combinedState.reverbSendGain()
			);
		}

		return applyCameraSubmersionIfNeeded(camera, combinedState);
	}

	private static PathEvaluation probeBestDiffractionPath(
			Level level,
			Vec3 sourcePos,
			Vec3 listenerPos,
			double directDist,
			BlockPos emitterBlockPos,
			float directLossDb,
			BlockPos.MutableBlockPos mutablePos
	) {
		Vec3 dir = listenerPos.subtract(sourcePos).scale(1.0 / directDist);

		// Construct orthonormal basis (right, upPerp) perpendicular to source->listener ray
		Vec3 right = new Vec3(-dir.z, 0.0, dir.x);
		if (right.lengthSqr() < 1.0e-4) {
			right = new Vec3(1.0, 0.0, 0.0);
		} else {
			right = right.normalize();
		}
		Vec3 upPerp = right.cross(dir).normalize();
		if (upPerp.y < 0.0) {
			upPerp = upPerp.scale(-1.0);
		}

		double nearOffset = Math.min(2.1, Math.max(1.1, directDist * 0.36));
		double midOffset = Math.min(3.0, Math.max(1.4, directDist * 0.46));

		// 10 candidate portals: left/right/over near listener, left/right/over/under at midpoint, left/right/over near source
		double[] tFractions = {0.74, 0.74, 0.74, 0.50, 0.50, 0.50, 0.50, 0.26, 0.26, 0.26};
		double[] rOffsets = {nearOffset, -nearOffset, 0.0, midOffset, -midOffset, 0.0, 0.0, nearOffset, -nearOffset, 0.0};
		double[] uOffsets = {0.0, 0.0, nearOffset * 0.9, 0.0, 0.0, midOffset * 0.85, -nearOffset * 0.75, 0.0, 0.0, nearOffset * 0.9};

		float[] scratchThickness = new float[MATERIAL_COUNT];
		PathEvaluation best = null;

		for (int i = 0; i < tFractions.length; i++) {
			Vec3 base = sourcePos.lerp(listenerPos, tFractions[i]);
			Vec3 waypoint = base.add(right.scale(rOffsets[i])).add(upPerp.scale(uOffsets[i]));

			int wx = (int) Math.floor(waypoint.x);
			int wy = (int) Math.floor(waypoint.y);
			int wz = (int) Math.floor(waypoint.z);
			if (!level.hasChunk(wx >> 4, wz >> 4) || wy < level.getMinY() || wy >= level.getMaxY()) {
				continue;
			}
			mutablePos.set(wx, wy, wz);
			if (level.getBlockState(mutablePos).isCollisionShapeFullBlock(level, mutablePos)) {
				// Waypoint itself is embedded inside solid wall; cannot act as an open diffraction aperture
				continue;
			}

			double leg1 = sourcePos.distanceTo(waypoint);
			double leg2 = waypoint.distanceTo(listenerPos);
			double detour = Math.max(0.0, (leg1 + leg2) - directDist);

			// Maekawa Fresnel diffraction penalty for bending sound around a corner by path detour ΔL
			float diffractLossDb = (float) (4.4 + 6.8 * Math.log(1.0 + 2.5 * detour));
			if (diffractLossDb >= directLossDb + 4.0f) {
				continue;
			}

			for (int m = 0; m < MATERIAL_COUNT; m++) {
				scratchThickness[m] = 0.0f;
			}
			traceRaySegment(level, sourcePos, waypoint, emitterBlockPos, scratchThickness, mutablePos);
			traceRaySegment(level, waypoint, listenerPos, emitterBlockPos, scratchThickness, mutablePos);

			// Short-wavelength high frequencies diffract poorly around corners
			float diffractCutoffCap = (float) Math.max(460.0, 4600.0 / (1.0 + 1.85 * detour));
			PathEvaluation candidate = evaluateMaterialPath(scratchThickness, diffractLossDb, diffractCutoffCap);

			if (best == null || candidate.totalLossDb < best.totalLossDb) {
				best = candidate;
			}
		}

		return best;
	}

	private static WallOcclusionState combineDirectAndDiffracted(
			PathEvaluation direct,
			PathEvaluation diffracted
	) {
		if (diffracted == null || diffracted.totalLossDb >= direct.totalLossDb + 5.0f) {
			return direct.toState();
		}

		// Sum acoustic power arriving through the wall + acoustic power diffracting around open portals
		double pDirect = Math.pow(10.0, -direct.totalLossDb / 10.0);
		double pDiffract = Math.pow(10.0, -diffracted.totalLossDb / 10.0);
		double pTotal = pDirect + pDiffract;
		if (pTotal <= 1.0e-9) {
			return direct.toState();
		}

		float wDirect = (float) (pDirect / pTotal);
		float wDiffract = (float) (pDiffract / pTotal);

		float combinedLossDb = (float) (-10.0 * Math.log10(pTotal));
		float gainMult = lossDbToGain(combinedLossDb);

		WallOcclusionState sDir = direct.toState();
		WallOcclusionState sDif = diffracted.toState();

		// Log-frequency blend weighted by arriving acoustic power
		float cutoff = (float) (Math.pow(sDir.lowpassCutoffHz(), wDirect) * Math.pow(sDif.lowpassCutoffHz(), wDiffract));
		float hpf = (float) (Math.pow(sDir.highpassCutoffHz(), wDirect) * Math.pow(sDif.highpassCutoffHz(), wDiffract));
		float lpQ = sDir.lowpassQ() * wDirect + sDif.lowpassQ() * wDiffract;
		float formHz = (float) (Math.pow(sDir.formantFreqHz(), wDirect) * Math.pow(sDif.formantFreqHz(), wDiffract));
		float formDb = sDir.formantGainDb() * wDirect + sDif.formantGainDb() * wDiffract;
		float formQ = sDir.formantQ() * wDirect + sDif.formantQ() * wDiffract;
		float dirLf = sDir.directGainLf() * wDirect + sDif.directGainLf() * wDiffract;
		float dirHf = sDir.directGainHf() * wDirect + sDif.directGainHf() * wDiffract;
		int chamber = (wDirect >= wDiffract) ? sDir.reverbChamber() : sDif.reverbChamber();
		float revSend = sDir.reverbSendGain() * wDirect + sDif.reverbSendGain() * wDiffract;

		return new WallOcclusionState(
				gainMult,
				cutoff,
				lpQ,
				hpf,
				formHz,
				formDb,
				formQ,
				dirLf,
				dirHf,
				chamber,
				revSend
		);
	}

	private static PathEvaluation evaluateMaterialPath(
			float[] thicknessByMaterial,
			float extraDiffractionLossDb,
			float diffractionCutoffCapHz
	) {
		float materialLossDb = 0.0f;
		float minMaterialCutoffHz = 20000.0f;
		int distinctLayers = 0;

		float[] perMatLoss = new float[MATERIAL_COUNT];
		for (int i = 0; i < MATERIAL_COUNT; i++) {
			float thick = thicknessByMaterial[i];
			if (thick > 0.002f) {
				WallMaterialProfile mat = MATERIALS[i];
				float loss = mat.computeLossDb(thick);
				perMatLoss[i] = loss;
				materialLossDb += loss;

				float matCutoff = mat.computeCutoffHz(thick);
				if (matCutoff < minMaterialCutoffHz) {
					minMaterialCutoffHz = matCutoff;
				}
				distinctLayers++;
			}
		}

		float totalLossDb = materialLossDb + extraDiffractionLossDb;
		if (totalLossDb <= 0.05f && diffractionCutoffCapHz >= 19500.0f) {
			return new PathEvaluation(0.0f, WallOcclusionState.CLEAR_AIR);
		}

		// Series cascade tightening when multiple distinct wall materials are layered (e.g. Wood + Wool)
		if (distinctLayers >= 2) {
			minMaterialCutoffHz = Math.max(105.0f, minMaterialCutoffHz * (float) Math.pow(0.84, distinctLayers - 1));
		}

		float finalCutoffHz = Math.min(minMaterialCutoffHz, diffractionCutoffCapHz);
		float gainMult = lossDbToGain(totalLossDb);

		if (materialLossDb <= 0.05f) {
			// Pure air diffraction around an open corner/doorway (no wall penetration)
			float diffHf = Math.max(0.08f, Math.min(1.0f, finalCutoffHz / 5000.0f));
			WallOcclusionState diffOnly = new WallOcclusionState(
					gainMult,
					finalCutoffHz,
					0.707f,
					26.0f,
					500.0f,
					0.0f,
					0.707f,
					1.00f,
					diffHf,
					OpenAlEfxManager.CHAMBER_NONE,
					0.0f
			);
			return new PathEvaluation(totalLossDb, diffOnly);
		}

		// Weighted material character across traversed wall layers
		float lowpassQ = 0.0f;
		float maxHpf = 24.0f;
		double logFormantFreq = 0.0;
		float formantGainDb = 0.0f;
		float formantQ = 0.0f;
		float directLf = 0.0f;
		float directHf = 1.0f;
		float reverbSend = 0.0f;
		int dominantChamber = OpenAlEfxManager.CHAMBER_NONE;
		float dominantChamberWeight = 0.0f;
		float[] chamberWeights = new float[3];

		for (int i = 0; i < MATERIAL_COUNT; i++) {
			float loss = perMatLoss[i];
			if (loss <= 0.001f) {
				continue;
			}
			float w = loss / materialLossDb;
			WallMaterialProfile mat = MATERIALS[i];
			float thick = thicknessByMaterial[i];

			lowpassQ += mat.lowpassQ * w;
			float layerHpf = mat.highpassCutoffHz * Math.min(1.30f, 0.75f + 0.25f * thick);
			if (layerHpf > maxHpf) {
				maxHpf = 24.0f + (layerHpf - 24.0f) * Math.min(1.0f, w + 0.35f);
			}
			logFormantFreq += Math.log(mat.formantFreqHz) * w;
			formantGainDb += mat.formantGainDb * w;
			formantQ += mat.formantQ * w;
			directLf += mat.directGainLf * w;
			// Series HF absorption multiplies across barriers
			float layerHf = (float) Math.pow(mat.directGainHf, Math.min(2.2f, 0.55f + 0.45f * thick));
			directHf = Math.min(directHf, layerHf);
			reverbSend += mat.reverbSend * w;

			if (mat.reverbChamber >= 0 && mat.reverbChamber < chamberWeights.length) {
				chamberWeights[mat.reverbChamber] += w * mat.reverbSend;
				if (chamberWeights[mat.reverbChamber] > dominantChamberWeight) {
					dominantChamberWeight = chamberWeights[mat.reverbChamber];
					dominantChamber = mat.reverbChamber;
				}
			}
		}

		// If porous wool/fabric accounts for a significant share of the wall, damp chamber reverb accordingly
		float woolShare = perMatLoss[WallMaterialProfile.WOOL_FABRIC.ordinal()] / materialLossDb;
		if (woolShare > 0.15f) {
			reverbSend *= Math.max(0.0f, 1.0f - woolShare * 1.25f);
			if (reverbSend < 0.02f) {
				dominantChamber = OpenAlEfxManager.CHAMBER_NONE;
			}
		}

		// Smoothly blend material coloration in as barrier loss grows from 0 dB -> 6 dB
		float occStrength = Math.min(1.0f, materialLossDb / 6.0f);
		float blendedLpQ = 0.707f + (lowpassQ - 0.707f) * occStrength;
		float blendedHpf = 24.0f + (maxHpf - 24.0f) * occStrength;
		float formantFreqHz = (float) Math.exp(logFormantFreq);
		float blendedFormantDb = formantGainDb * occStrength;
		float blendedFormantQ = Math.max(0.60f, formantQ);
		float blendedDirectLf = 1.0f + (directLf - 1.0f) * occStrength;
		float diffHfCap = Math.max(0.08f, Math.min(1.0f, diffractionCutoffCapHz / 5000.0f));
		float blendedDirectHf = Math.min(diffHfCap, 1.0f + (directHf - 1.0f) * occStrength);
		float blendedReverb = reverbSend * occStrength;

		WallOcclusionState state = new WallOcclusionState(
				gainMult,
				finalCutoffHz,
				blendedLpQ,
				blendedHpf,
				formantFreqHz,
				blendedFormantDb,
				blendedFormantQ,
				blendedDirectLf,
				blendedDirectHf,
				dominantChamber,
				blendedReverb
		);
		return new PathEvaluation(totalLossDb, state);
	}

	private static WallOcclusionState applyCameraSubmersionIfNeeded(Camera camera, WallOcclusionState base) {
		if (camera == null || !camera.isInitialized()) {
			return base;
		}
		FogType fog = camera.getFluidInCamera();
		if (fog != FogType.WATER && fog != FogType.LAVA) {
			return base;
		}
		WallMaterialProfile fluid = WallMaterialProfile.FLUID_SUBMERGED;
		float subGain = (float) Math.pow(10.0, -fluid.firstBlockLossDb / 20.0);
		return new WallOcclusionState(
				base.gainMultiplier() * subGain,
				Math.min(base.lowpassCutoffHz(), fluid.oneBlockCutoffHz),
				Math.max(base.lowpassQ(), fluid.lowpassQ),
				base.highpassCutoffHz(),
				(base.lowpassCutoffHz() < 350.0f) ? base.formantFreqHz() : fluid.formantFreqHz,
				(base.lowpassCutoffHz() < 350.0f) ? base.formantGainDb() : fluid.formantGainDb,
				(base.lowpassCutoffHz() < 350.0f) ? base.formantQ() : fluid.formantQ,
				base.directGainLf() * fluid.directGainLf,
				Math.min(base.directGainHf(), fluid.directGainHf),
				OpenAlEfxManager.CHAMBER_STONE,
				Math.max(base.reverbSendGain(), fluid.reverbSend)
		);
	}

	private static float lossDbToGain(float lossDb) {
		if (lossDb <= 0.0f) {
			return 1.0f;
		}
		if (lossDb >= 56.0f) {
			return 0.0f;
		}
		float linear = (float) Math.pow(10.0, -lossDb / 20.0);
		// Smoothly taper final -46 dB .. -56 dB floor to true 0.0 behind thick soundproof walls
		if (lossDb > 46.0f) {
			linear *= (56.0f - lossDb) / 10.0f;
		}
		return Math.max(0.0f, Math.min(1.0f, linear));
	}

	/**
	 * Exact 3D Amanatides &amp; Woo DDA voxel traversal accumulating per-material acoustic thickness.
	 */
	private static void traceRaySegment(
			Level level,
			Vec3 start,
			Vec3 end,
			BlockPos ignoredSourcePos,
			float[] accumThickness,
			BlockPos.MutableBlockPos mutablePos
	) {
		double dx = end.x - start.x;
		double dy = end.y - start.y;
		double dz = end.z - start.z;
		double totalDist = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (totalDist < 0.05) {
			return;
		}

		double dirX = dx / totalDist;
		double dirY = dy / totalDist;
		double dirZ = dz / totalDist;

		int bx = (int) Math.floor(start.x);
		int by = (int) Math.floor(start.y);
		int bz = (int) Math.floor(start.z);

		int endBx = (int) Math.floor(end.x);
		int endBy = (int) Math.floor(end.y);
		int endBz = (int) Math.floor(end.z);

		int stepX = (dirX > 0.0) ? 1 : (dirX < 0.0 ? -1 : 0);
		int stepY = (dirY > 0.0) ? 1 : (dirY < 0.0 ? -1 : 0);
		int stepZ = (dirZ > 0.0) ? 1 : (dirZ < 0.0 ? -1 : 0);

		double tDeltaX = (stepX != 0) ? Math.abs(1.0 / dirX) : Double.POSITIVE_INFINITY;
		double tDeltaY = (stepY != 0) ? Math.abs(1.0 / dirY) : Double.POSITIVE_INFINITY;
		double tDeltaZ = (stepZ != 0) ? Math.abs(1.0 / dirZ) : Double.POSITIVE_INFINITY;

		double tMaxX = (stepX > 0)
				? ((bx + 1.0 - start.x) * tDeltaX)
				: (stepX < 0 ? ((start.x - bx) * tDeltaX) : Double.POSITIVE_INFINITY);
		double tMaxY = (stepY > 0)
				? ((by + 1.0 - start.y) * tDeltaY)
				: (stepY < 0 ? ((start.y - by) * tDeltaY) : Double.POSITIVE_INFINITY);
		double tMaxZ = (stepZ > 0)
				? ((bz + 1.0 - start.z) * tDeltaZ)
				: (stepZ < 0 ? ((start.z - bz) * tDeltaZ) : Double.POSITIVE_INFINITY);

		int minY = level.getMinY();
		int maxY = level.getMaxY();
		int maxSteps = Math.min(MAX_DDA_STEPS, (int) (totalDist * 3.0) + 8);
		double tEnter = 0.0;

		for (int step = 0; step < maxSteps && tEnter < totalDist; step++) {
			double nextBoundary = Math.min(tMaxX, Math.min(tMaxY, tMaxZ));
			double tExit = Math.min(totalDist, nextBoundary);
			double segLen = tExit - tEnter;

			if (segLen > 1.0e-4
					&& by >= minY && by < maxY
					&& !(ignoredSourcePos != null
					&& bx == ignoredSourcePos.getX()
					&& by == ignoredSourcePos.getY()
					&& bz == ignoredSourcePos.getZ())
					&& level.hasChunk(bx >> 4, bz >> 4)) {

				mutablePos.set(bx, by, bz);
				BlockState state = level.getBlockState(mutablePos);

				if (!state.isAir()
						&& !state.is(Mp3PlayerMod.BOOMBOX_BLOCK)
						&& !state.is(Mp3PlayerMod.SPEAKER_BLOCK)) {

					FluidState fluid = state.getFluidState();
					if (!fluid.isEmpty()) {
						float fluidFill = Math.max(0.25f, fluid.getAmount() / 8.0f);
						accumThickness[WallMaterialProfile.FLUID_SUBMERGED.ordinal()] += (float) (segLen * fluidFill);
					}

					if (state.isCollisionShapeFullBlock(level, mutablePos)) {
						float geomThick = (float) Math.max(0.05, Math.min(1.75, segLen));
						WallMaterialProfile mat = WallMaterialProfile.classify(level, mutablePos, state);
						float effThick = WallMaterialProfile.adjustEffectiveBarrierThickness(
								level, mutablePos, state, mat, geomThick
						);
						accumThickness[mat.ordinal()] += effThick;
					} else {
						VoxelShape shape = state.getCollisionShape(level, mutablePos);
						if (shape.isEmpty() && state.getSoundType() == net.minecraft.world.level.block.SoundType.COBWEB) {
							shape = state.getShape(level, mutablePos);
						}
						if (!shape.isEmpty()) {
							BlockHitResult enterHit = shape.clip(start, end, mutablePos);
							if (enterHit != null) {
								BlockHitResult exitHit = shape.clip(end, start, mutablePos);
								float geomThick = (exitHit != null)
										? (float) enterHit.getLocation().distanceTo(exitHit.getLocation())
										: 0.25f;
								geomThick = Math.max(0.08f, Math.min(1.50f, geomThick));
								WallMaterialProfile mat = WallMaterialProfile.classify(level, mutablePos, state);
								float effThick = WallMaterialProfile.adjustEffectiveBarrierThickness(
										level, mutablePos, state, mat, geomThick
								);
								accumThickness[mat.ordinal()] += effThick;
							}
						}
					}
				}
			}

			if (bx == endBx && by == endBy && bz == endBz) {
				break;
			}
			if (nextBoundary >= totalDist) {
				break;
			}

			tEnter = nextBoundary;
			if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
				bx += stepX;
				tMaxX += tDeltaX;
			} else if (tMaxY <= tMaxZ) {
				by += stepY;
				tMaxY += tDeltaY;
			} else {
				bz += stepZ;
				tMaxZ += tDeltaZ;
			}
		}
	}

	private record PathEvaluation(float totalLossDb, WallOcclusionState state) {
		WallOcclusionState toState() {
			return state;
		}
	}
}
