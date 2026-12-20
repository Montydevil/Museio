import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Player.kt'
s = open(P, encoding='utf-8').read()

# 1. Ensure MutableInteractionSource is imported if not present
if 'import androidx.compose.foundation.interaction.MutableInteractionSource' not in s:
    s = s.replace(
        'import androidx.compose.foundation.background\n',
        'import androidx.compose.foundation.background\nimport androidx.compose.foundation.interaction.MutableInteractionSource\n',
    )

# 2. Adjust animation duration from 560ms to 320ms for snappier, responsive feel
s = s.replace(
    'animateFloatAsState(if (showLyrics) 1f else 0f, tween(560, easing = FastOutSlowInEasing)',
    'animateFloatAsState(if (showLyrics) 1f else 0f, tween(320, easing = FastOutSlowInEasing)',
)

# 3. Disable click ripple overlay on artwork AsyncImage
s = re.sub(
    r'\.clickable\s*\{\s*showLyrics\s*=\s*true\s*\}',
    '.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showLyrics = true }',
    s,
)

# 4. Disable click ripple overlay on LyricsPane
s = re.sub(
    r'\.clickable\s*\{\s*showLyrics\s*=\s*false\s*\}',
    '.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showLyrics = false }',
    s,
)

# 5. Clean, symmetrical cross-fade & scale curves without ghosting
s = re.sub(
    r'alpha\s*=\s*\(1f\s*-\s*t\s*\*\s*1\.4f\)\.coerceIn\(0f,\s*1f\)',
    'alpha = (1f - t).coerceIn(0f, 1f)',
    s,
)
s = re.sub(
    r'val\s*s\s*=\s*1f\s*\+\s*0\.08f\s*\*\s*t',
    'val s = 1f + 0.04f * t',
    s,
)
s = re.sub(
    r'alpha\s*=\s*\(\(t\s*-\s*0\.15f\)\s*/\s*0\.85f\)\.coerceIn\(0f,\s*1f\)',
    'alpha = t.coerceIn(0f, 1f)',
    s,
)
s = re.sub(
    r'val\s*s\s*=\s*0\.96f\s*\+\s*0\.04f\s*\*\s*t',
    'val s = 0.98f + 0.02f * t',
    s,
)

open(P, 'w', encoding='utf-8', newline='\n').write(s)
print('Applied ripple removal and tuned transition timing in Player.kt')
