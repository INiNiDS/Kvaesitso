package de.mm20.launcher2.b2m

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import coil.request.SuccessResult
import de.mm20.launcher2.preferences.ui.UiSettings
import de.mm20.launcher2.themes.ThemeRepository
import de.mm20.launcher2.themes.colors.ColorScheme
import de.mm20.launcher2.themes.colors.Colors
import de.mm20.launcher2.themes.colors.CorePalette
import de.mm20.launcher2.themes.colors.StaticColor
import dynamiccolor.ColorSpec
import dynamiccolor.DynamicScheme
import hct.Hct
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import scheme.SchemeTonalSpot
import java.util.UUID

/**
 * Turns the palette returned by /api/launcher/theme into a native Kvaesitso
 * colour theme and, optionally, into a generated wallpaper.
 */
class B2mThemeManager(
    private val context: Context,
    private val configStore: B2mConfigStore,
    private val themeRepository: ThemeRepository,
    private val uiSettings: UiSettings,
    private val api: B2mApi,
) {
    private val imageLoader: ImageLoader by lazy {
        ImageLoader.Builder(context)
            .components {
                add(SvgDecoder.Factory())
            }
            .build()
    }

    suspend fun apply(theme: B2mTheme?, config: B2mConfig = configStore.current()) {
        if (theme == null) return
        if (config.applyTheme) {
            runCatching { applyColors(theme) }
        }
        if (config.applyWallpaper) {
            runCatching { applyWallpaper(theme, config) }
        }
    }

    private suspend fun applyColors(theme: B2mTheme) = withContext(Dispatchers.IO) {
        val seed = parseHexColor(theme.colors.primary, 0xFF5B6CFF.toInt())
        val light = SchemeTonalSpot(
            Hct.fromInt(seed),
            false,
            0.0,
            ColorSpec.SpecVersion.SPEC_2026,
        )
        val dark = SchemeTonalSpot(
            Hct.fromInt(seed),
            true,
            0.0,
            ColorSpec.SpecVersion.SPEC_2026,
        )
        val name = "B2M · ${theme.name.ifBlank { "Weekly" }}".take(80)
        val colors = Colors(
            id = B2M_COLORS_ID,
            name = name,
            corePalette = CorePalette(
                primary = light.primaryPaletteKeyColor,
                secondary = light.secondaryPaletteKeyColor,
                tertiary = light.tertiaryPaletteKeyColor,
                neutral = light.neutralPaletteKeyColor,
                neutralVariant = light.neutralVariantPaletteKeyColor,
                error = light.errorPalette.keyColor.toInt(),
            ),
            lightColorScheme = colorScheme(light),
            darkColorScheme = colorScheme(dark),
        )
        val existing = themeRepository.colors.get(B2M_COLORS_ID).first()
        if (existing == null) {
            themeRepository.colors.createAwait(colors)
        } else {
            themeRepository.colors.updateAwait(colors)
        }
        if (uiSettings.colorsId.first() != B2M_COLORS_ID) {
            uiSettings.setColorsId(B2M_COLORS_ID)
        }
    }

    private suspend fun applyWallpaper(theme: B2mTheme, config: B2mConfig) = withContext(Dispatchers.IO) {
        val url = api.wallpaperUrl(config, theme.wallpaperUrl.ifBlank { "/api/launcher/wallpaper.svg" })
        val key = "${theme.weekStart}|${theme.name}|${theme.wallpaperUrl}"
        if (configStore.getLastWallpaperKey() == key) return@withContext

        val manager = WallpaperManager.getInstance(context)
        val metrics = context.resources.displayMetrics
        val width = (manager.desiredMinimumWidth.takeIf { it > 0 } ?: metrics.widthPixels)
            .coerceIn(720, 2160)
        val height = (manager.desiredMinimumHeight.takeIf { it > 0 } ?: metrics.heightPixels)
            .coerceIn(1280, 3840)

        val request = ImageRequest.Builder(context)
            .data(url)
            .size(width, height)
            .allowHardware(false)
            .build()
        val result = imageLoader.execute(request)
        if (result !is SuccessResult) return@withContext

        val bitmap = result.drawable.toBitmap(width, height, Bitmap.Config.ARGB_8888)
        manager.setBitmap(
            bitmap,
            null,
            true,
            WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
        )
        if (!bitmap.isRecycled) bitmap.recycle()
        configStore.setLastWallpaperKey(key)
    }

    private fun colorScheme(scheme: DynamicScheme): ColorScheme = ColorScheme(
        primary = StaticColor(scheme.primary),
        onPrimary = StaticColor(scheme.onPrimary),
        primaryContainer = StaticColor(scheme.primaryContainer),
        onPrimaryContainer = StaticColor(scheme.onPrimaryContainer),
        secondary = StaticColor(scheme.secondary),
        onSecondary = StaticColor(scheme.onSecondary),
        secondaryContainer = StaticColor(scheme.secondaryContainer),
        onSecondaryContainer = StaticColor(scheme.onSecondaryContainer),
        tertiary = StaticColor(scheme.tertiary),
        onTertiary = StaticColor(scheme.onTertiary),
        tertiaryContainer = StaticColor(scheme.tertiaryContainer),
        onTertiaryContainer = StaticColor(scheme.onTertiaryContainer),
        error = StaticColor(scheme.error),
        onError = StaticColor(scheme.onError),
        errorContainer = StaticColor(scheme.errorContainer),
        onErrorContainer = StaticColor(scheme.onErrorContainer),
        surface = StaticColor(scheme.surface),
        onSurface = StaticColor(scheme.onSurface),
        onSurfaceVariant = StaticColor(scheme.onSurfaceVariant),
        outline = StaticColor(scheme.outline),
        outlineVariant = StaticColor(scheme.outlineVariant),
        inverseSurface = StaticColor(scheme.inverseSurface),
        inverseOnSurface = StaticColor(scheme.inverseOnSurface),
        inversePrimary = StaticColor(scheme.inversePrimary),
        surfaceDim = StaticColor(scheme.surfaceDim),
        surfaceBright = StaticColor(scheme.surfaceBright),
        surfaceContainerLowest = StaticColor(scheme.surfaceContainerLowest),
        surfaceContainerLow = StaticColor(scheme.surfaceContainerLow),
        surfaceContainer = StaticColor(scheme.surfaceContainer),
        surfaceContainerHigh = StaticColor(scheme.surfaceContainerHigh),
        surfaceContainerHighest = StaticColor(scheme.surfaceContainerHighest),
        background = StaticColor(scheme.background),
        onBackground = StaticColor(scheme.onBackground),
        surfaceTint = StaticColor(scheme.surfaceTint),
        scrim = StaticColor(scheme.scrim),
        surfaceVariant = StaticColor(scheme.surfaceVariant),
    )

    companion object {
        val B2M_COLORS_ID: UUID = UUID.fromString("b2a2c0de-0000-4000-8000-000000000001")
    }
}
