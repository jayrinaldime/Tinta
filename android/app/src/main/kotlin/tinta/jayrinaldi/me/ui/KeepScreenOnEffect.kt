package tinta.jayrinaldi.me.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * Keeps the screen awake while [keepAwake] is true (e.g. during an active foreground BLE upload).
 */
@Composable
fun KeepScreenOnEffect(keepAwake: Boolean) {
    val activity = LocalActivity.current
    DisposableEffect(activity, keepAwake) {
        val window = activity?.window
        if (window != null && keepAwake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null && keepAwake) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}
