package io.github.johnnycube.poctos.ui.time

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalAccessibilityManager
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * How long a message that goes by itself stays: [shown], or longer where the user asked Android for more time to read ("Time
 * to take action" in the accessibility settings). Android keeps two times, one for what is read and one for what has controls;
 * the longer one counts here, whichever of them that setting writes. For messages and for waiting only. The limits that protect something, as
 * the write window, the lock and the clipboard, stay as they are.
 */
@Composable
fun recommendedTimeout(shown: Duration): Duration = LocalAccessibilityManager.current
    ?.calculateRecommendedTimeoutMillis(shown.inWholeMilliseconds, containsIcons = false, containsText = true, containsControls = true)
    ?.milliseconds
    ?: shown
