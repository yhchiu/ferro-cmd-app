package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Test

class ThemeJsonCodecTest {
    @Test fun roundTripsFullCustomThemeSpec() {
        val original = CustomThemeSpec(
            id = "forest-oled",
            name = "Forest OLED",
            basePreset = ThemePreset.FerroGreen.id,
            light = PaletteColorOverrides(
                primary = 0xFF1B5E20,
                onPrimary = 0xFFFFFFFF,
                surface = 0xFFFAFAFA,
            ),
            dark = PaletteColorOverrides(
                primary = 0xFF81C784,
                surface = 0xFF101812,
            ),
            oledBlack = PaletteColorOverrides(
                primary = 0xFFA5D6A7,
                outlineVariant = 0xFF1F2B21,
            ),
            folder = FolderColorOverrides(
                back = 0xFF2E7D32,
                frontTop = 0xFF66BB6A,
                frontBottom = 0xFF43A047,
                sheet = 0xFFC8E6C9,
                paperAccent = 0xFF1B5E20,
            ),
            files = FileColorOverrides(
                pdf = 0xFFE53935,
                archive = 0xFFFB8C00,
                extensions = mapOf("kt" to 0xFF7F52FF, "rs" to 0xFFDEA584),
            ),
            chrome = ChromeColorOverrides(
                activePaneContainer = 0xFF1B5E20,
                onActivePaneContainer = 0xFFFFFFFF,
                selectedItemContainer = 0x401B5E20,
                topBarContainer = 0xFF000000,
                bottomBarContainer = 0xFF0B0F0C,
            ),
        )

        val encoded = ThemeJsonCodec.encode(original)
        val decoded = ThemeJsonCodec.decode(encoded)
        assertEquals(original, decoded)
        assertTrue(encoded.contains("#401B5E20"))
        assertTrue(encoded.contains("#1B5E20"))
    }

    @Test fun ignoresUnknownFutureFieldsAndNormalizesExtensions() {
        val json = """
            {
              "schemaVersion": 1,
              "id": "custom-1",
              "name": "Custom",
              "futureFlag": true,
              "futureSection": { "nested": [1, 2, 3] },
              "files": {
                "extensions": {
                  ".KT": "#7f52ff",
                  "py": "#3776ab"
                }
              }
            }
        """.trimIndent()

        val decoded = ThemeJsonCodec.decode(json)
        assertEquals("custom-1", decoded.id)
        assertEquals(ThemePreset.FerroGreen.id, decoded.basePreset)
        assertEquals(0xFF7F52FFL, decoded.files?.extensions?.get("kt"))
        assertEquals(0xFF3776ABL, decoded.files?.extensions?.get("py"))
    }

    @Test fun rejectsInvalidSchemaColorsAndSyntax() {
        assertThrows(IllegalArgumentException::class.java) {
            ThemeJsonCodec.decode("""{"schemaVersion": 99, "id": "a", "name": "A"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeJsonCodec.decode("""{"schemaVersion": 1, "id": "a", "name": "A", "light": {"primary": "123456"}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeJsonCodec.decode("""{"schemaVersion": 1, "id": "a", "name": "A", "light": {"primary": "#12345"}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeJsonCodec.decode("""{"schemaVersion": 1, "id": "", "name": "A"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ThemeJsonCodec.decode("""not json""")
        }
    }

    @Test fun hexFormattingAndParsingHandleOpaqueAndTranslucentArgb() {
        assertEquals(0xFF006E60L, parseArgbHex("#006E60"))
        assertEquals(0x80006E60L, parseArgbHex("#80006E60"))
        assertEquals("#006E60", formatArgbHex(0xFF006E60L))
        assertEquals("#80006E60", formatArgbHex(0x80006E60L))
    }
}
