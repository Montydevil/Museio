#!/bin/sh
set -e
f=src/index.ts
[ -f "$f" ] || { echo 'Run this from the aiomusic folder'; exit 1; }
if grep -q registerSpotify "$f"; then echo 'Already applied'; exit 0; fi
cp "$f" "$f.bak"
sed -i "/easynews.js';/a import { registerSpotify } from './spotify.js';" "$f"
sed -i "/^app.register(fastifyStatic/i registerSpotify(app, userCfg, fail);" "$f"
if [ "$(grep -c registerSpotify "$f")" != 2 ]; then cp "$f.bak" "$f"; echo 'Patch did not apply cleanly; restored'; exit 1; fi
echo 'Applied. Rebuild the container now.'
