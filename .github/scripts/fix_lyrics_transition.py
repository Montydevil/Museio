import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Player.kt'
s = open(P, encoding='utf-8').read()

# 1. Remove carved(artShape) and background(PH) from artwork AsyncImage
s = re.sub(
    r'\.clickable\s*\{\s*showLyrics\s*=\s*true\s*\}(\.background\(PH\))?(\.carved\(artShape\))?',
    '.clickable { showLyrics = true }',
    s,
)

# 2. Remove blurBy(60f * (1f - t)) from LyricsPane
s = s.replace('blurBy(60f * (1f - t))', '// blur removed for clean transition')

open(P, 'w', encoding='utf-8', newline='\n').write(s)
print('Updated Player.kt successfully')
