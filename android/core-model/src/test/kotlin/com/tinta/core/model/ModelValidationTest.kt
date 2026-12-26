package com.tinta.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ModelValidationTest {
    private val json = Json { prettyPrint = false }

    @Test
    fun clampSwitchIntervalEnforcesHardwareBounds() {
        assertEquals(MIN_SWITCH_INTERVAL_SEC, clampSwitchInterval(-10))
        assertEquals(MIN_SWITCH_INTERVAL_SEC, clampSwitchInterval(0))
        assertEquals(MIN_SWITCH_INTERVAL_SEC, clampSwitchInterval(29))
        assertEquals(MIN_SWITCH_INTERVAL_SEC, clampSwitchInterval(30))
        assertEquals(1800, clampSwitchInterval(1800))
        assertEquals(MAX_SWITCH_INTERVAL_SEC, clampSwitchInterval(65_535))
        assertEquals(MAX_SWITCH_INTERVAL_SEC, clampSwitchInterval(65_536))
        assertEquals(MAX_SWITCH_INTERVAL_SEC, clampSwitchInterval(999_999))
    }

    @Test
    fun activeSlidesForUploadSlicesToMaxSlots() {
        val nineIds = List(9) { newEntityId() }
        val configNine = SlideshowConfig(slideOrder = nineIds)
        val activeFromNine = configNine.activeSlidesForUpload()
        assertEquals(6, activeFromNine.size)
        assertEquals(nineIds.take(6), activeFromNine)

        val fourIds = List(4) { newEntityId() }
        val configFour = SlideshowConfig(slideOrder = fourIds)
        assertEquals(fourIds, configFour.activeSlidesForUpload())

        val emptyConfig = SlideshowConfig(slideOrder = emptyList())
        assertTrue(emptyConfig.activeSlidesForUpload().isEmpty())

        assertEquals(nineIds.take(4), nineIds.activeSlidesForUpload(maxSlideshowSlots = 4))
    }

    @Test
    fun targetDeviceSpecCompatibilityChecksDimensionsAndColorCount() {
        val base = TargetDeviceSpec(model = "inkcard-A0-6", width = 552, height = 768, colorCount = 6)
        val sameSpecDifferentModel =
            TargetDeviceSpec(model = "desk-clone", width = 552, height = 768, colorCount = 6)
        val differentWidth =
            TargetDeviceSpec(model = "inkcard-A0-6", width = 600, height = 768, colorCount = 6)
        val differentHeight =
            TargetDeviceSpec(model = "inkcard-A0-6", width = 552, height = 800, colorCount = 6)
        val differentColors =
            TargetDeviceSpec(model = "inkcard-A0-4", width = 552, height = 768, colorCount = 4)

        assertTrue(base.isCompatibleWith(sameSpecDifferentModel))
        assertFalse(base.isCompatibleWith(differentWidth))
        assertFalse(base.isCompatibleWith(differentHeight))
        assertFalse(base.isCompatibleWith(differentColors))
    }

    @Test
    fun projectMetadataRoundTripsLosslessly() {
        val original =
            ProjectMetadata(
                name = "Japan Trip",
                targetDevice = TargetDeviceSpec(),
                createdAtEpochMs = 1_797_944_700_000L,
                updatedAtEpochMs = 1_797_945_120_000L,
            )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<ProjectMetadata>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun slideshowConfigRoundTripsLosslessly() {
        val original =
            SlideshowConfig(
                switchIntervalSec = clampSwitchInterval(3_600),
                slideOrder = List(3) { newEntityId() },
            )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<SlideshowConfig>(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun slideItemWithMultilingualTextLayersRoundTripsLosslessly() {
        val englishLayer =
            TextLayer(
                text = "Kyoto Sunset",
                x = 0.5f,
                y = 0.12f,
                sizeSp = 40f,
                rotationDeg = 4.25f,
                font = TextFont.CLEAN,
                colorHex = "#FFFF00",
                style = TextBoxStyle.PILL,
            )
        val japaneseLayer =
            TextLayer(
                text = "京都の夕日",
                x = 0.5f,
                y = 0.85f,
                sizeSp = 36f,
                rotationDeg = -6.5f,
                font = TextFont.MEME,
                colorHex = "#FFFFFF",
                style = TextBoxStyle.OUTLINE,
            )
        val original =
            SlideItem(
                label = "Kyoto Sunset",
                sourceWidth = 1536,
                sourceHeight = 2048,
                transform = CropTransform(scale = 1.35f, offsetX = -0.04f, offsetY = 0.08f, rotationDegrees = 90),
                adjustments =
                    ImageAdjustments(
                        preset = ProcessingPreset.ADAPTIVE_ATKINSON,
                        brightness = 1.12f,
                        contrast = 1.05f,
                        saturation = 1.20f,
                        simulatePhysicalEInk = true,
                    ),
                textLayers = listOf(englishLayer, japaneseLayer),
            )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<SlideItem>(encoded)
        assertEquals(original, decoded)
        assertEquals("京都の夕日", decoded.textLayers[1].text)
        assertEquals(-6.5f, decoded.textLayers[1].rotationDeg)
        assertEquals("#FFFF00", decoded.textLayers[0].colorHex)
    }

    @Test
    fun generatedIdsAreValidUniqueUuids() {
        val project =
            ProjectMetadata(
                name = "Desk Vibes",
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L,
            )
        val slide = SlideItem(label = "Sample", sourceWidth = 552, sourceHeight = 768)
        val textLayer = TextLayer(text = "Hello")

        val ids = listOf(project.id, slide.id, textLayer.id, newEntityId(), newEntityId())
        assertEquals(ids.size, ids.toSet().size)
        ids.forEach { id ->
            val parsed = UUID.fromString(id)
            assertEquals(id, parsed.toString())
            assertNotEquals("0", id)
            assertNotEquals("1", id)
        }
    }

    @Test
    fun canvasBackgroundValidationClampsGradientStopsToTwoThroughFour() {
        assertEquals(CanvasBackground.DEFAULT_GRADIENT_COLORS, CanvasBackground.clampGradientStops(emptyList()))
        assertEquals(listOf("#FF0000", "#FF0000"), CanvasBackground.clampGradientStops(listOf("#FF0000")))
        assertEquals(
            listOf("#000000", "#FFFFFF"),
            CanvasBackground.gradient(listOf("#000000", "#FFFFFF")).clampedColors(),
        )
        assertEquals(
            listOf("#FF0000", "#FFFF00", "#00FF00", "#0000FF"),
            CanvasBackground
                .gradient(
                    listOf("#FF0000", "#FFFF00", "#00FF00", "#0000FF", "#000000"),
                ).clampedColors(),
        )
    }

    @Test
    fun legacyV1SlideAndTextLayerDeserializeWithBackwardCompatibleDefaults() {
        val legacyJson =
            """
            {
              "schemaVersion": 1,
              "id": "11111111-1111-4111-8111-111111111111",
              "label": "Legacy Photo",
              "sourceFile": "11111111-1111-4111-8111-111111111111.jpg",
              "thumbFile": "11111111-1111-4111-8111-111111111111.thumb.png",
              "sourceWidth": 552,
              "sourceHeight": 768,
              "textLayers": [
                {
                  "id": "22222222-2222-4222-8222-222222222222",
                  "text": "OLD",
                  "x": 0.5,
                  "y": 0.5,
                  "sizeSp": 36.0,
                  "rotationDeg": 0.0,
                  "font": "MEME",
                  "colorHex": "#FFFFFF",
                  "style": "OUTLINE"
                }
              ]
            }
            """.trimIndent()

        val decoded = json.decodeFromString<SlideItem>(legacyJson)
        assertEquals(null, decoded.background)
        assertEquals(CanvasBackground.Photo, decoded.effectiveBackground)
        assertTrue(decoded.usesPhotoBackground)
        assertEquals(null, decoded.textLayers.first().pillColorHex)
        assertEquals(null, decoded.textLayers.first().outlineColorHex)
    }

    @Test
    fun solidAndGradientSlidesWithCustomPillOutlineColorsRoundTrip() {
        val slide =
            SlideItem(
                label = "Desk Sign",
                sourceWidth = 552,
                sourceHeight = 768,
                background =
                    CanvasBackground.gradient(
                        colorsHex = listOf("#FFFF00", "#FF0000", "#0000FF"),
                        direction = GradientDirection.DIAGONAL_TL_BR,
                    ),
                textLayers =
                    listOf(
                        TextLayer(
                            text = "FOCUS",
                            style = TextBoxStyle.PILL,
                            colorHex = "#FFFFFF",
                            pillColorHex = "#0000FF",
                            outlineColorHex = "#FFFF00",
                        ),
                    ),
            )
        val encoded = json.encodeToString(slide)
        val decoded = json.decodeFromString<SlideItem>(encoded)
        assertEquals(slide, decoded)
        assertFalse(decoded.usesPhotoBackground)
        assertEquals("#0000FF", decoded.textLayers.first().pillColorHex)
        assertEquals("#FFFF00", decoded.textLayers.first().outlineColorHex)
    }

    @Test
    fun projectOrientationLogicalDimensionsAndLegacyDeserialization() {
        val spec = TargetDeviceSpec(width = 552, height = 768)
        assertEquals(552, spec.logicalWidth(ProjectOrientation.PORTRAIT))
        assertEquals(768, spec.logicalHeight(ProjectOrientation.PORTRAIT))
        assertEquals(768, spec.logicalWidth(ProjectOrientation.LANDSCAPE_CW))
        assertEquals(552, spec.logicalHeight(ProjectOrientation.LANDSCAPE_CW))
        assertEquals(768, spec.logicalWidth(ProjectOrientation.LANDSCAPE_CCW))
        assertEquals(552, spec.logicalHeight(ProjectOrientation.LANDSCAPE_CCW))
        assertEquals(ProjectOrientation.LANDSCAPE_CCW, ProjectOrientation.LANDSCAPE_CW.flippedLandscape())
        assertEquals(ProjectOrientation.LANDSCAPE_CW, ProjectOrientation.LANDSCAPE_CCW.flippedLandscape())

        val legacyProjectJson =
            """
            {
              "schemaVersion": 1,
              "id": "33333333-3333-4333-8333-333333333333",
              "name": "Legacy Portrait",
              "createdAtEpochMs": 1000,
              "updatedAtEpochMs": 2000
            }
            """.trimIndent()
        val decoded = json.decodeFromString<ProjectMetadata>(legacyProjectJson)
        assertEquals(ProjectOrientation.PORTRAIT, decoded.orientation)
    }

    @Test
    fun displayIdentityFormatsMacFirstAndCustomLabels() {
        assertEquals("DD:45:28", lastThreeMacOctets("aa:bb:cc:dd:45:28"))
        assertEquals("DD:45:28", lastThreeMacOctets("AA-BB-CC-DD-45-28"))
        assertEquals("CUSTOM", lastThreeMacOctets("custom"))

        // Unnamed BLE display defaults to full MAC + 3-octet pill (no redundant model name)
        val unnamed =
            DisplayProfile(
                id = "1",
                bleAddress = "aa:bb:cc:dd:45:28",
                nickname = "",
            ).displayIdentity()
        assertFalse(unnamed.hasCustomLabel)
        assertEquals("AA:BB:CC:DD:45:28", unnamed.primaryTitle)
        assertEquals("", unnamed.secondarySubtitle)
        assertEquals("DD:45:28", unnamed.pillTitle)

        // Raw model name copied into nickname is still treated as unnamed
        val modelOnly =
            DisplayProfile(
                id = "2",
                bleAddress = "AA:BB:CC:DD:45:28",
                nickname = "inkcard-A0-6",
            ).displayIdentity()
        assertFalse(modelOnly.hasCustomLabel)
        assertEquals("AA:BB:CC:DD:45:28", modelOnly.primaryTitle)
        assertEquals("DD:45:28", modelOnly.pillTitle)

        // Custom local label becomes primary title and pill title with MAC underneath
        val custom =
            DisplayProfile(
                id = "3",
                bleAddress = "AA:BB:CC:DD:45:28",
                nickname = "Meeting Room",
            ).displayIdentity()
        assertTrue(custom.hasCustomLabel)
        assertEquals("Meeting Room", custom.primaryTitle)
        assertEquals("AA:BB:CC:DD:45:28", custom.secondarySubtitle)
        assertEquals("Meeting Room", custom.pillTitle)

        // Offline fallback profile keeps its name
        val offline =
            DisplayProfile(
                id = "4",
                bleAddress = null,
                nickname = "My E-Ink Display",
            ).displayIdentity()
        assertFalse(offline.hasCustomLabel)
        assertEquals("My E-Ink Display", offline.primaryTitle)
        assertEquals("Offline profile · 552 × 768", offline.secondarySubtitle)
        assertEquals("My E-Ink Display", offline.pillTitle)
    }

    @Test
    fun imageAndShapeLayersRoundTripAndPreserveUnifiedZIndexOrder() {
        val img =
            ImageLayer(
                assetFileName = "overlay-logo.png",
                x = 0.25f,
                y = 0.75f,
                scale = 0.35f,
                rotationDeg = 12f,
                zIndex = 2,
            )
        val shape =
            ShapeLayer(
                type = ShapeType.ROUNDED_RECT,
                x = 0.5f,
                y = 0.5f,
                widthNorm = 0.6f,
                heightNorm = 0.3f,
                rotationDeg = -5f,
                fillColorHex = "#FFFF00",
                strokeColorHex = "#000000",
                strokeWidthDp = 6f,
                zIndex = 0,
            )
        val text =
            TextLayer(
                text = "BADGE",
                zIndex = 1,
            )
        val slide =
            SlideItem(
                label = "Layered",
                sourceWidth = 552,
                sourceHeight = 768,
                textLayers = listOf(text),
                imageLayers = listOf(img),
                shapeLayers = listOf(shape),
            )

        val encoded = json.encodeToString(slide)
        val decoded = json.decodeFromString<SlideItem>(encoded)
        assertEquals(slide, decoded)
        assertTrue(decoded.hasOverlays)
        assertEquals(3, decoded.nextOverlayZIndex)
        assertEquals(
            listOf(shape.id, text.id, img.id),
            decoded.orderedOverlays().map { it.id },
        )
    }

    @Test
    fun legacySlideWithoutOverlayArraysDeserializesWithEmptyLists() {
        val legacyJson =
            """
            {
              "schemaVersion": 1,
              "id": "44444444-4444-4444-8444-444444444444",
              "label": "Legacy Slide",
              "sourceWidth": 552,
              "sourceHeight": 768
            }
            """.trimIndent()
        val decoded = json.decodeFromString<SlideItem>(legacyJson)
        assertTrue(decoded.imageLayers.isEmpty())
        assertTrue(decoded.shapeLayers.isEmpty())
        assertFalse(decoded.hasOverlays)
        assertEquals(0, decoded.nextOverlayZIndex)
    }

    @Test
    fun uploadStateClampedFractionGuardsNaNAndBounds() {
        assertEquals(0f, UploadState.Uploading("D", fraction = Float.NaN).clampedFraction, 0.0001f)
        assertEquals(0f, UploadState.Uploading("D", fraction = -0.5f).clampedFraction, 0.0001f)
        assertEquals(1f, UploadState.Uploading("D", fraction = 1.5f).clampedFraction, 0.0001f)
        assertEquals(0.42f, UploadState.Uploading("D", fraction = 0.42f).clampedFraction, 0.0001f)
    }

    @Test
    fun displayProfileDefaultIdIsValidUuid() {
        val profile = DisplayProfile(nickname = "Desk")
        assertTrue(profile.id.isNotBlank())
    }
}
