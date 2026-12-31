package com.mangaplus.cleaner.engine

import com.mangaplus.cleaner.core.BitMask
import com.mangaplus.cleaner.core.ImageBuffer
import com.mangaplus.cleaner.core.IntRect
import com.mangaplus.cleaner.detect.Balloon
import com.mangaplus.cleaner.inpaint.InpaintStrategy
import com.mangaplus.cleaner.mask.TextMaskResult
import com.mangaplus.cleaner.style.SourceTextStyle
import com.mangaplus.cleaner.typeset.TypesetOptions

/** How detached text (SFX, background shouts) is treated. */
enum class SfxMode {
	/** Leave original SFX untouched (safest, artwork stays intact). */
	LEAVE,

	/** Clean and re-letter SFX like dialogue. */
	TRANSLATE,
}

/** What the caller wants from the engine. */
data class CleanerOptions(
	val translateDialogue: Boolean = true,
	val sfxMode: SfxMode = SfxMode.LEAVE,
	val inpaintStrategy: InpaintStrategy = InpaintStrategy.AUTO,
	val keepSourceStyle: Boolean = true,
	val fontScale: Float = 1f,
	val colorOverride: Int? = null,
	val preserveBalloonBorders: Boolean = true,
	val maskDilationBoost: Int = 0,
	val maxWorkingSide: Int = 2048,
	val typeset: TypesetOptions = TypesetOptions(),
	val debugKeepMasks: Boolean = false,
	/**
	 * Never sample pixels of *other* text blocks while reconstructing a hole. Turning this
	 * off can copy neighbouring letters into the result, so keep it on.
	 */
	val forbidNeighbourMasks: Boolean = true,
	/**
	 * Second pass: after cleaning, look for ink that survived (thin bars, dots that the
	 * component filter dropped) and inpaint it too. Cheap and very visible in quality.
	 */
	val retouchResidualInk: Boolean = true,
)

enum class CleanUnitKind {
	DIALOGUE,
	NARRATION,
	SFX,
}

/**
 * One balloon after cleaning, ready to be lettered.
 */
data class CleanUnit(
	val index: Int,
	val kind: CleanUnitKind,
	val balloon: Balloon,
	val mask: TextMaskResult,
	val style: SourceTextStyle,
	val box: IntRect,
	val sourceText: String,
	val translatedText: String?,
	val cleanedMask: BitMask,
)

data class CleanStats(
	val balloonCount: Int,
	val dialogueCount: Int,
	val sfxCount: Int,
	val maskedPixels: Int,
	val inpaintBackend: String,
	val elapsedMs: Long,
)

/**
 * Result of a full page clean: reconstructed image plus the lettering plan.
 * The text itself is drawn by the platform renderer (Android Canvas / StaticLayout).
 */
data class CleanResult(
	val image: ImageBuffer,
	val units: List<CleanUnit>,
	val balloons: List<Balloon>,
	val stats: CleanStats,
)
