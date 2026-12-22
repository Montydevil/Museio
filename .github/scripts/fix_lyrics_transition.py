import re
import sys

P = 'android/app/src/main/java/app/aiomusic/Player.kt'
s = open(P, encoding='utf-8').read()

# Replace hard if (showLyrics) toggle with smooth AnimatedVisibility collapse
OLD_BLOCK = """                    if (showLyrics) {
                        Spacer(Modifier.height(14.dp))
                    } else {
                    CarvedLine(Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        PlayerAction(Icons.Filled.Cast, "Output", showOutput, glow, Modifier.width(88.dp)) { showOutput = true }
                        if (isPod) SpeedAction(vm, glow, Modifier.width(88.dp))
                        PlayerAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue, glow, Modifier.width(88.dp)) { vm.showQueue = true }
                    }
                    }"""

NEW_BLOCK = """                    androidx.compose.animation.AnimatedVisibility(
                        visible = !showLyrics,
                        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(240)),
                        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)),
                    ) {
                        Column {
                            CarvedLine(Modifier.padding(top = 6.dp))
                            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                PlayerAction(Icons.Filled.Cast, "Output", showOutput, glow, Modifier.width(88.dp)) { showOutput = true }
                                if (isPod) SpeedAction(vm, glow, Modifier.width(88.dp))
                                PlayerAction(Icons.AutoMirrored.Filled.QueueMusic, "Queue", vm.showQueue, glow, Modifier.width(88.dp)) { vm.showQueue = true }
                            }
                        }
                    }"""

if OLD_BLOCK in s:
    s = s.replace(OLD_BLOCK, NEW_BLOCK)
    print("Replaced bottom action block with AnimatedVisibility")
else:
    print("Warning: OLD_BLOCK not matched directly")

open(P, 'w', encoding='utf-8', newline='\n').write(s)
