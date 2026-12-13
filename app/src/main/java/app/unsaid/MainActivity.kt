package app.unsaid

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import app.unsaid.ui.AppRoot

class MainActivity : FragmentActivity() {
    private val container get() = (application as UnsaidApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        // FR-008: block screenshots/screen recording and blank the recents thumbnail for every screen.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppRoot(container, this) }
    }

    override fun onStart() {
        super.onStart()
        container.onAppStarted()
    }

    override fun onStop() {
        super.onStop() // let ViewModels/lifecycle observers react (e.g. stop recording) before the session is torn down
        container.onAppStopped()
    }
}
