package com.example.tsukuyomi

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.tsukuyomi.ui.theme.TsukuyomiTheme

/**
 * The bottom-screen UI. Shown on the Thor's secondary display via the
 * Presentation API. Tapping a word here pauses "video" later; for now
 * taps just prove that touch works on this screen.
 */
class DictionaryPresentation(
    private val activity: ComponentActivity,
    display: Display
) : Presentation(activity, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            // Dialogs don't get these wired automatically; borrow the activity's.
            setViewTreeLifecycleOwner(activity)
            setViewTreeViewModelStoreOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                TsukuyomiTheme {
                    DictionaryScreen()
                }
            }
        }
        setContentView(composeView)
    }
}

@Composable
fun DictionaryScreen() {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Dictionary", fontSize = 32.sp, color = Color.White)
            Text(
                "Bottom screen taps: ${SharedState.bottomScreenTaps.value}",
                fontSize = 14.sp,
                color = Color.White
            )
            // Sample sentence: each word is tappable.
            Text(
                text = "今日 は 学校 に 行きます",
                fontSize = 28.sp,
                color = Color.White,
                modifier = Modifier.clickable {
                    SharedState.bottomScreenTaps.value++
                    SharedState.lastWordTapped.value = "学校"
                }
            )
            val last = SharedState.lastWordTapped.value
            if (last != null) {
                Text(
                    "学校 (がっこう) — School\nLast word tapped: $last",
                    fontSize = 20.sp,
                    color = Color.White
                )
            }
        }
    }
}
