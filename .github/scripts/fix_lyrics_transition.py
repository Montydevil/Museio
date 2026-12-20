import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Player.kt'
s = open(P, encoding='utf-8').read()

target = """.clickable { showLyrics = true }.background(PH).carved(artShape)"""
if target not in s:
    print("Already applied or pattern mismatch")
    sys.exit(0)

s = s.replace("""blurBy(60f * t)""", """// blur removed to prevent white shadow bloom""")
s = s.replace(""".clickable { showLyrics = true }.background(PH).carved(artShape)""", """.clickable { showLyrics = true }.carved(artShape)""")

open(P, 'w', encoding='utf-8', newline='\n').write(s)
print("Updated Player.kt successfully")
