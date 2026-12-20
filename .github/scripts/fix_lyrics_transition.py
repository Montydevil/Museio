import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Player.kt'
s = open(P, encoding='utf-8').read()

# 1. Clean up artwork AsyncImage modifiers: remove background(PH) and carved(artShape)
s = re.sub(
    r'\.clickable\s*\{\s*showLyrics\s*=\s*true\s*\}(\.background\(PH\))?(\.carved\(artShape\))?',
    '.clickable { showLyrics = true }',
    s,
)

# 2. Remove blur on lyrics
s = s.replace('blurBy(60f * (1f - t))', '// blur removed for 60fps')

# 3. Optimize container padding so layout doesn't remeasure every frame:
# Replace animated slab horizontal padding with constant 10.dp
s = s.replace(
    'padding(horizontal = (10f * (1f - lyricsT)).dp, vertical = 10.dp)',
    'padding(horizontal = 10.dp, vertical = 10.dp)',
)

# Replace animated column horizontal padding with constant 16.dp
s = s.replace(
    'padding(horizontal = (20f - 18f * lyricsT).dp)',
    'padding(horizontal = 16.dp)',
)

# Replace animated controls padding with constant
s = s.replace(
    'padding(horizontal = (18f * lyricsT).dp).shrinkLayout(0.8f) { lyricsT }',
    'graphicsLayer { scaleX = 1f - 0.12f * lyricsT; scaleY = 1f - 0.12f * lyricsT; transformOrigin = TransformOrigin(0.5f, 1f) }',
)

# 4. Clean cross-fade for artwork and lyrics without overlap bleed
OLD_ART_BOX = """                        Box(
                            Modifier.size(side).graphicsLayer {
                                val t = lyricsT
                                alpha = 1f - t
                                val s = 1f + 0.10f * t
                                scaleX = s
                                scaleY = s
                                // blur removed to prevent white shadow bloom
                            },
                        )"""

NEW_ART_BOX = """                        Box(
                            Modifier.size(side).graphicsLayer {
                                val t = lyricsT
                                alpha = (1f - t * 1.4f).coerceIn(0f, 1f)
                                val s = 1f + 0.08f * t
                                scaleX = s
                                scaleY = s
                            },
                        )"""

s = s.replace(OLD_ART_BOX, NEW_ART_BOX)

OLD_LYRICS_PANE = """                        if (lyricsT > 0.001f) {
                            LyricsPane(
                                vm, glow,
                                Modifier.fillMaxSize().clickable { showLyrics = false }.graphicsLayer {
                                    val t = lyricsT
                                    alpha = t
                                    val s = 0.96f + 0.04f * t
                                    scaleX = s
                                    scaleY = s
                                    // blur removed for clean transition
                                },
                            )
                        }"""

NEW_LYRICS_PANE = """                        if (lyricsT > 0.01f) {
                            LyricsPane(
                                vm, glow,
                                Modifier.fillMaxSize().clickable { showLyrics = false }.graphicsLayer {
                                    val t = lyricsT
                                    alpha = ((t - 0.15f) / 0.85f).coerceIn(0f, 1f)
                                    val s = 0.96f + 0.04f * t
                                    scaleX = s
                                    scaleY = s
                                },
                            )
                        }"""

s = s.replace(OLD_LYRICS_PANE, NEW_LYRICS_PANE)

open(P, 'w', encoding='utf-8', newline='\n').write(s)
print('Optimized Player.kt for 60fps smooth transition')
