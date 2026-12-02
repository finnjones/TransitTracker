@file:OptIn(ExperimentalNativeApi::class)

package app.transittracker.ui.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import app.transittracker.model.WallClock
import app.transittracker.ui.app.AppController
import app.transittracker.ui.app.AppDeps
import app.transittracker.ui.app.TransitTrackerApp
import app.transittracker.ui.feature.map.BasemapStore
import app.transittracker.ui.gallery.Screenshots
import app.transittracker.ui.gallery.ShotContent
import app.transittracker.ui.platform.IosPlatformServices
import kotlinx.coroutines.flow.MutableStateFlow
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIViewController
import kotlin.experimental.ExperimentalNativeApi

// The Kotlin side of the iOS shell (iosApp/). Swift calls these from the main thread:
// `IosAppKt.makeDemoHost(onDarkTheme:)` and, in debug builds, `IosAppKt.makeShotHost(name:)`.

/** The app's view controller and what the shell forwards to it. */
class IosAppHost internal constructor(
    val viewController: UIViewController,
    private val controller: AppController?,
) {
    /** System back (the edge swipe). False on a tab root, where there is nothing to go back to. */
    fun back(): Boolean = controller?.onBack() ?: false
}

/** The real-clock wall clock. */
private val SystemWallClock = WallClock { (NSDate().timeIntervalSince1970 * 1000).toLong() }

/**
 * The demo graph (Android's `demo` flavour): the fake core, planner, sample trips and places on
 * the real clock, with the real platform services (permissions, location, links). Nothing is
 * stored between launches, no server is contacted and push is off. [onDarkTheme] tells the shell
 * whether the app's theme is dark, so the status bar icons can match.
 */
fun makeDemoHost(onDarkTheme: (Boolean) -> Unit): IosAppHost {
    val platform = IosPlatformServices(
        appVersion = "${IosPlatformServices.bundleVersion()} demo",
        deviceId = MutableStateFlow("demo-device"),
        isDebugBuild = Platform.isDebugBinary,
    )
    return host(AppDeps.fake(clock = SystemWallClock, platform = platform), onDarkTheme)
}

private fun host(deps: AppDeps, onDarkTheme: (Boolean) -> Unit): IosAppHost {
    val controller = AppController()
    // Visible from now on; the notifications below follow the app in and out of the background.
    controller.onForeground()
    val center = NSNotificationCenter.defaultCenter
    val main = NSOperationQueue.mainQueue
    center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, main) { _ -> controller.onForeground() }
    center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, main) { _ -> controller.onBackground() }
    val vc = ComposeUIViewController {
        TransitTrackerApp(deps, controller = controller, onDarkTheme = onDarkTheme)
    }
    return IosAppHost(vc, controller)
}

/**
 * Debug builds only: one screenshot from the catalogue ([Screenshots.all], what the debug gallery
 * lists) by [name], drawn exactly as the JVM harness draws it (`./gradlew :app:ui:screenshots`):
 * its own size in dp from the top-left corner (scaled down to the screen's width if wider),
 * ignoring the safe area, so the two can be compared apart from the system's status bar and home
 * indicator (iosApp/scripts/compare-screenshots.swift). Once it has drawn, it creates
 * [SHOT_READY_FILE] in the app's temporary directory, which iosApp/scripts/screenshots.sh waits for
 * (a debug build can take several seconds over the larger shots). Null for an unknown name.
 */
fun makeShotHost(name: String): IosAppHost? {
    val shot = Screenshots.all.firstOrNull { it.name == name } ?: return null
    val vc = ComposeUIViewController {
        // As the harness does: the base map loads in the background, so wait for it first.
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            BasemapStore.load()
            ready = true
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            // Shots wider than the screen (the transition filmstrips) are scaled down to fit.
            val scale = minOf(1f, maxWidth.value / shot.widthDp)
            if (ready) {
                Box(
                    Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        .requiredSize(shot.widthDp.dp, shot.heightDp.dp)
                        // The harness has no status bar, notch or keyboard: screens that keep
                        // clear of them (WindowInsets.safeDrawing) lay out as they do there.
                        .consumeWindowInsets(WindowInsets.safeDrawing),
                ) { ShotContent(shot) }
                LaunchedEffect(Unit) {
                    // A few frames, as the harness settles before it captures, then say so.
                    repeat(SETTLE_FRAMES) { withFrameNanos { } }
                    NSFileManager.defaultManager.createFileAtPath(NSTemporaryDirectory() + SHOT_READY_FILE, null, null)
                }
            }
        }
    }
    return IosAppHost(vc, null)
}

/** Created in the app's temporary directory once a [makeShotHost] shot has drawn. */
const val SHOT_READY_FILE = "tt-shot-ready"
private const val SETTLE_FRAMES = 16

/** The catalogue's names, for scripts that screenshot every shot. */
fun shotNames(): List<String> = Screenshots.all.map { it.name }
