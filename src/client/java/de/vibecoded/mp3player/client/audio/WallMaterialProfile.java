package de.vibecoded.mp3player.client.audio;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Physical acoustic material profiles for Minecraft blocks.
 *
 * <p>Each material family models a distinct real-world acoustic transmission signature:
 * <ul>
 *   <li>{@link #WOOL_FABRIC} — Porous fibrous soundproofing (wool, carpet, sponge, snow, moss, sculk):
 *       extreme high/mid absorption, overdamped non-resonant roll-off, scooped mids, zero room reflection.</li>
 *   <li>{@link #WOOD_TIMBER} — Hollow/panel resonant timber (planks, logs, wooden doors, bookshelves):
 *       moderate attenuation with warm low-mid panel vibration resonance (~255 Hz) and warm wooden room body.</li>
 *   <li>{@link #HEAVY_STONE} — High-mass masonry (stone, deepslate, bricks, concrete, obsidian, terracotta):
 *       heavy mass-law attenuation crushing vocals/highs while letting deep ~92 Hz sub-bass throb through.</li>
 *   <li>{@link #GLASS_CRYSTAL} — Rigid thin glass/ice/crystal barrier (glass blocks, window panes, ice, amethyst):
 *       reflects sub-bass (high-pass cut) while transmitting a distinct ~1350 Hz pane coincidence tone.</li>
 *   <li>{@link #METAL_PLATE} — Dense metallic barrier (iron, copper, gold, netherite, metal doors, anvils):
 *       heavy attenuation with tight low-cut and narrow ~760 Hz sheet-metal ringing resonance.</li>
 *   <li>{@link #EARTH_SOIL} — Granular/viscous soil (dirt, sand, gravel, mud, clay):
 *       non-resonant damped low-end transmission with minimal reflection.</li>
 *   <li>{@link #FOLIAGE_ORGANIC} — Light porous foliage (leaves, vines, cobwebs, slime/honey):
 *       gentle high-frequency scattering without heavy bass loss.</li>
 *   <li>{@link #FLUID_SUBMERGED} — Liquid immersion (water, lava):
 *       deep ~260 Hz underwater hydro-resonant low-pass filtering.</li>
 * </ul>
 */
public enum WallMaterialProfile {
	WOOL_FABRIC(
			13.2f,  // firstBlockLossDb (strong porous absorption, yet audible pillowy thud on 1 block)
			12.5f,  // extraBlockLossDb (~-26 dB behind 2 blocks, ~-38+ dB soundproof studio behind 3!)
			340.0f, // 1-block 4th-order (-24 dB/oct) lowpass cutoff Hz
			0.56f,  // overdamped lowpass Q (zero resonant ring — flat pillow roll-off)
			46.0f,  // gentle sub-boom damping without erasing bass completely on 1 block
			680.0f, // upper-bass / mid absorption center Hz
			-6.0f,  // -6.0 dB porous mid-scoop (removes all woody warmth & vocal boxiness!)
			0.85f,  // formant Q
			0.85f,  // OpenAL direct LF gain
			0.018f, // instant OpenAL direct HF gain (-35 dB @ 5 kHz)
			OpenAlEfxManager.CHAMBER_NONE,
			0.00f   // 100% dead anechoic (zero reverb!)
	),

	WOOD_TIMBER(
			8.6f,   // firstBlockLossDb (~0.37x amplitude — wood vibrates & transmits!)
			6.6f,   // extraBlockLossDb
			710.0f, // 1-block 4th-order lowpass cutoff Hz (warm chords & bass audible)
			0.92f,  // musical resonant knee
			30.0f,  // full warm bass
			255.0f, // hollow timber wall/door panel resonance Hz
			6.5f,   // +6.5 dB warm woody low-mid resonance!
			1.45f,  // wood panel Q
			1.00f,  // full LF gain
			0.11f,  // warm muffled HF shelf
			OpenAlEfxManager.CHAMBER_WOOD,
			0.30f   // warm short wooden room body
	),

	HEAVY_STONE(
			13.5f,  // firstBlockLossDb (~0.21x amplitude — heavy mass-law reflection)
			10.2f,  // extraBlockLossDb
			270.0f, // 1-block 4th-order lowpass cutoff Hz (crushes vocals/snares completely)
			0.96f,  // firm sub-bass knee
			25.0f,  // deep foundation sub-bass preserved
			92.0f,  // structural masonry sub-bass throb Hz
			6.0f,   // +6.0 dB nightclub concrete sub-bass rumble!
			1.35f,  // sub-bass Q
			1.00f,  // full sub-bass LF
			0.022f, // -33 dB instant HF cut
			OpenAlEfxManager.CHAMBER_STONE,
			0.25f   // deep low-frequency masonry rumble
	),

	GLASS_CRYSTAL(
			11.5f,  // firstBlockLossDb (solid muffled drop behind closed glass)
			8.2f,   // extraBlockLossDb
			1280.0f,// 1-block 4th-order lowpass cutoff Hz (rolls off air > 1.3 kHz)
			0.95f,  // crisp rigid knee
			135.0f, // rolls off deep sub-bass (< 135 Hz) like rigid window glass
			1180.0f,// glass-pane coincidence frequency Hz
			3.8f,   // +3.8 dB "behind-glass-window" upper-mid clarity without overpowering muffling
			1.85f,  // narrow glass pane Q
			0.52f,  // instant OpenAL sub-bass attenuation
			0.16f,  // instant HF veil
			OpenAlEfxManager.CHAMBER_RIGID,
			0.16f   // crisp glass reflection
	),

	METAL_PLATE(
			14.0f,  // firstBlockLossDb (dense barrier)
			10.8f,  // extraBlockLossDb
			610.0f, // 1-block 4th-order lowpass cutoff Hz
			1.18f,  // resonant metallic knee
			88.0f,  // tight low-cut
			740.0f, // sheet-metal structural ring Hz
			6.2f,   // +6.2 dB narrow metallic resonance!
			2.35f,  // high-Q metallic ring
			0.66f,  // tight LF
			0.055f, // steep HF cut
			OpenAlEfxManager.CHAMBER_RIGID,
			0.28f   // metallic chamber shimmer
	),

	EARTH_SOIL(
			11.6f,  // firstBlockLossDb
			9.2f,   // extraBlockLossDb
			330.0f, // 1-block 4th-order lowpass cutoff Hz
			0.64f,  // damped granular soil knee
			38.0f,  // soft bass
			150.0f, // gentle earthen warmth
			1.8f,   // mild low boost
			0.80f,
			0.88f,
			0.032f,
			OpenAlEfxManager.CHAMBER_STONE,
			0.05f   // almost dead earthen damping
	),

	FOLIAGE_ORGANIC(
			2.8f,   // light leaf/hedge scattering dB
			2.4f,
			2850.0f,// gentle high-frequency leaf shading
			0.707f,
			24.0f,
			1100.0f,
			-1.2f,
			0.70f,
			1.00f,
			0.52f,
			OpenAlEfxManager.CHAMBER_NONE,
			0.00f
	),

	FLUID_SUBMERGED(
			10.0f,  // underwater immersion loss
			4.8f,
			255.0f, // classic deep underwater muffled cutoff
			1.24f,  // liquid hydro-resonant peak
			28.0f,
			215.0f,
			4.2f,
			1.40f,
			0.95f,
			0.020f,
			OpenAlEfxManager.CHAMBER_STONE,
			0.22f
	);

	public final float firstBlockLossDb;
	public final float extraBlockLossDb;
	public final float oneBlockCutoffHz;
	public final float lowpassQ;
	public final float highpassCutoffHz;
	public final float formantFreqHz;
	public final float formantGainDb;
	public final float formantQ;
	public final float directGainLf;
	public final float directGainHf;
	public final int reverbChamber;
	public final float reverbSend;

	WallMaterialProfile(
			float firstBlockLossDb,
			float extraBlockLossDb,
			float oneBlockCutoffHz,
			float lowpassQ,
			float highpassCutoffHz,
			float formantFreqHz,
			float formantGainDb,
			float formantQ,
			float directGainLf,
			float directGainHf,
			int reverbChamber,
			float reverbSend
	) {
		this.firstBlockLossDb = firstBlockLossDb;
		this.extraBlockLossDb = extraBlockLossDb;
		this.oneBlockCutoffHz = oneBlockCutoffHz;
		this.lowpassQ = lowpassQ;
		this.highpassCutoffHz = highpassCutoffHz;
		this.formantFreqHz = formantFreqHz;
		this.formantGainDb = formantGainDb;
		this.formantQ = formantQ;
		this.directGainLf = directGainLf;
		this.directGainHf = directGainHf;
		this.reverbChamber = reverbChamber;
		this.reverbSend = reverbSend;
	}

	/**
	 * Computes transmission loss in dB for a given effective material thickness (in blocks).
	 * Models the rapid initial air-to-wall impedance mismatch bounce on the first block
	 * followed by continuous bulk absorption across additional blocks.
	 */
	public float computeLossDb(float thicknessBlocks) {
		if (thicknessBlocks <= 0.001f) {
			return 0.0f;
		}
		if (thicknessBlocks <= 1.0f) {
			// Smoothly nonlinear ramp so even a 0.65-thick closed door has ~78% of 1-block loss
			float curved = (float) Math.pow(thicknessBlocks, 0.68);
			return firstBlockLossDb * curved;
		}
		return firstBlockLossDb + extraBlockLossDb * (thicknessBlocks - 1.0f);
	}

	/**
	 * Computes the 4th-order (-24 dB/oct) low-pass cutoff frequency in Hz for a given
	 * effective thickness of this material.
	 */
	public float computeCutoffHz(float thicknessBlocks) {
		if (thicknessBlocks <= 0.001f) {
			return 20000.0f;
		}
		if (thicknessBlocks < 1.0f) {
			// Exponential interpolation in log-frequency between 18000 Hz (air) and oneBlockCutoffHz
			float t = (float) Math.pow(thicknessBlocks, 0.72);
			return (float) (18000.0 * Math.pow(oneBlockCutoffHz / 18000.0, t));
		}
		// Deeper thickness continues lowering cutoff asymptotically toward deep structural sub-bass (105 Hz)
		float extra = thicknessBlocks - 1.0f;
		float decay = (float) Math.pow(0.56, Math.min(4.0f, extra));
		return Math.max(105.0f, 105.0f + (oneBlockCutoffHz - 105.0f) * decay);
	}

	/**
	 * Classifies any Minecraft {@link BlockState} into its physical acoustic material profile.
	 */
	public static WallMaterialProfile classify(BlockGetter level, BlockPos pos, BlockState state) {
		if (state == null) {
			return HEAVY_STONE;
		}

		// 1. Porous sound-absorbing blocks (Wool, Carpets, Beds, Sponge, Snow, Moss, Sculk)
		if (state.is(BlockTags.WOOL)
				|| state.is(BlockTags.WOOL_CARPETS)
				|| state.is(BlockTags.DAMPENS_VIBRATIONS)
				|| state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS)
				|| state.is(BlockTags.BEDS)
				|| state.is(BlockTags.SNOW)) {
			return WOOL_FABRIC;
		}

		SoundType sound = state.getSoundType();
		if (sound == SoundType.WOOL
				|| sound == SoundType.SPONGE
				|| sound == SoundType.WET_SPONGE
				|| sound == SoundType.SNOW
				|| sound == SoundType.POWDER_SNOW
				|| sound == SoundType.MOSS
				|| sound == SoundType.MOSS_CARPET
				|| sound == SoundType.SCULK
				|| sound == SoundType.SCULK_CATALYST
				|| sound == SoundType.SCULK_SENSOR
				|| sound == SoundType.SCULK_SHRIEKER
				|| sound == SoundType.SCULK_VEIN) {
			return WOOL_FABRIC;
		}

		// 2. Glass, Window Panes, Ice, and Crystal blocks
		if (state.is(BlockTags.IMPERMEABLE)
				|| state.is(BlockTags.ICE)
				|| state.is(BlockTags.CRYSTAL_SOUND_BLOCKS)
				|| sound == SoundType.GLASS
				|| sound == SoundType.AMETHYST
				|| sound == SoundType.AMETHYST_CLUSTER
				|| sound == SoundType.SMALL_AMETHYST_BUD
				|| sound == SoundType.MEDIUM_AMETHYST_BUD
				|| sound == SoundType.LARGE_AMETHYST_BUD
				|| sound == SoundType.FROGLIGHT) {
			return GLASS_CRYSTAL;
		}

		// 3. Timber & Wood Panel blocks (Planks, Logs, Wooden Doors/Trapdoors/Slabs/Stairs, Bamboo, Bookshelves)
		if (state.is(BlockTags.PLANKS)
				|| state.is(BlockTags.LOGS)
				|| state.is(BlockTags.WOODEN_DOORS)
				|| state.is(BlockTags.WOODEN_TRAPDOORS)
				|| state.is(BlockTags.WOODEN_SLABS)
				|| state.is(BlockTags.WOODEN_STAIRS)
				|| state.is(BlockTags.WOODEN_FENCES)
				|| state.is(BlockTags.WOODEN_SHELVES)
				|| state.is(BlockTags.FENCE_GATES)
				|| state.is(BlockTags.BAMBOO_BLOCKS)
				|| sound == SoundType.WOOD
				|| sound == SoundType.BAMBOO_WOOD
				|| sound == SoundType.BAMBOO
				|| sound == SoundType.CHERRY_WOOD
				|| sound == SoundType.NETHER_WOOD
				|| sound == SoundType.CHISELED_BOOKSHELF
				|| sound == SoundType.SHELF
				|| sound == SoundType.LADDER
				|| sound == SoundType.HANGING_SIGN
				|| sound == SoundType.BAMBOO_WOOD_HANGING_SIGN
				|| sound == SoundType.CHERRY_WOOD_HANGING_SIGN
				|| sound == SoundType.NETHER_WOOD_HANGING_SIGN) {
			return WOOD_TIMBER;
		}

		// 4. Leaves & Organic Foliage
		if (state.is(BlockTags.LEAVES)
				|| state.is(BlockTags.WART_BLOCKS)
				|| state.is(BlockTags.CAVE_VINES)
				|| sound == SoundType.AZALEA_LEAVES
				|| sound == SoundType.CHERRY_LEAVES
				|| sound == SoundType.VINE
				|| sound == SoundType.WEEPING_VINES
				|| sound == SoundType.TWISTING_VINES
				|| sound == SoundType.CAVE_VINES
				|| sound == SoundType.AZALEA
				|| sound == SoundType.FLOWERING_AZALEA
				|| sound == SoundType.WART_BLOCK
				|| sound == SoundType.SHROOMLIGHT
				|| sound == SoundType.FUNGUS
				|| sound == SoundType.MANGROVE_ROOTS
				|| sound == SoundType.SLIME_BLOCK
				|| sound == SoundType.HONEY_BLOCK
				|| sound == SoundType.COBWEB
				|| sound == SoundType.GRASS) {
			// Note: Grass Block uses SoundType.GRASS in vanilla, so distinguish Grass Block (DIRT tag) below!
			if (!state.is(BlockTags.DIRT)) {
				return FOLIAGE_ORGANIC;
			}
		}

		// 5. Metal, Iron, Copper, Netherite, Anvils, Metal Doors
		if (state.is(BlockTags.ANVIL)
				|| sound == SoundType.METAL
				|| sound == SoundType.COPPER
				|| sound == SoundType.COPPER_BULB
				|| sound == SoundType.COPPER_GRATE
				|| sound == SoundType.COPPER_GOLEM_STATUE
				|| sound == SoundType.ANVIL
				|| sound == SoundType.NETHERITE_BLOCK
				|| sound == SoundType.ANCIENT_DEBRIS
				|| sound == SoundType.LODESTONE
				|| sound == SoundType.CHAIN
				|| sound == SoundType.LANTERN
				|| sound == SoundType.HEAVY_CORE
				|| sound == SoundType.VAULT
				|| sound == SoundType.TRIAL_SPAWNER) {
			return METAL_PLATE;
		}

		// 6. Soil, Dirt, Sand, Gravel, Mud, Soul Sand
		if (state.is(BlockTags.DIRT)
				|| state.is(BlockTags.SAND)
				|| state.is(BlockTags.MUD)
				|| sound == SoundType.GRAVEL
				|| sound == SoundType.SUSPICIOUS_GRAVEL
				|| sound == SoundType.SAND
				|| sound == SoundType.SUSPICIOUS_SAND
				|| sound == SoundType.SOUL_SAND
				|| sound == SoundType.SOUL_SOIL
				|| sound == SoundType.MUD
				|| sound == SoundType.PACKED_MUD
				|| sound == SoundType.ROOTED_DIRT
				|| sound == SoundType.MUDDY_MANGROVE_ROOTS
				|| sound == SoundType.WET_GRASS
				|| sound == SoundType.NYLIUM) {
			return EARTH_SOIL;
		}

		// 7. Default solid masonry / stone / brick / concrete / obsidian / terracotta
		return HEAVY_STONE;
	}

	/**
	 * Adjusts raw geometric ray intersection thickness for thin architectural barriers
	 * (such as closed doors, trapdoors, glass window panes, and open metal bars/grates)
	 * and ultra-dense blocks (such as obsidian / reinforced deepslate).
	 */
	public static float adjustEffectiveBarrierThickness(
			BlockGetter level,
			BlockPos pos,
			BlockState state,
			WallMaterialProfile material,
			float geometricThickness
	) {
		if (geometricThickness <= 0.0001f) {
			return 0.0f;
		}
		Block block = state.getBlock();
		SoundType sound = state.getSoundType();

		// Open metal bars, copper grates, and fences allow air & sound to pass through gaps
		if (sound == SoundType.COPPER_GRATE || state.is(BlockTags.FENCES)) {
			return Math.min(geometricThickness, 0.14f);
		}
		if (block instanceof IronBarsBlock) {
			if (material == GLASS_CRYSTAL) {
				// Sealed glass window pane!
				return Math.max(geometricThickness, 0.68f);
			}
			// Open iron bars
			return Math.min(geometricThickness, 0.14f);
		}

		// Closed doors and closed trapdoors act as full room-sealing panels even though their VoxelShape is 3/16 thick
		if (state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)) {
			return Math.max(geometricThickness, 0.72f);
		}

		// Ultra-dense blocks (Obsidian, Crying Obsidian, Bedrock, Reinforced Deepslate) block even more mass-law energy
		if (material == HEAVY_STONE || material == METAL_PLATE) {
			float hardness = state.getDestroySpeed(level, pos);
			if (hardness < 0.0f || hardness >= 25.0f) {
				return geometricThickness * 1.35f;
			}
		}

		return geometricThickness;
	}
}
