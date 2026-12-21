@file:OptIn(ExperimentalForeignApi::class)

package app.transittracker.ui.platform

import app.transittracker.model.LatLng
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLAuthorizationStatus
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLLocationAccuracyBest
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSProcessInfoPowerStateDidChangeNotification
import platform.Foundation.NSURL
import platform.Foundation.isLowPowerModeEnabled
import platform.Foundation.timeIntervalSinceDate
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import kotlin.coroutines.resume

/**
 * [PlatformServices] on iOS, the twin of Android's `AndroidPlatformServices`. One per app,
 * created on the main thread by the shell.
 *
 * - Location: `CLLocationManager`, "When In Use" only (plan section 1).
 * - Notifications: `UNUserNotificationCenter` authorisation.
 * - Reduce motion and battery saver: `UIAccessibilityIsReduceMotionEnabled` and Low Power Mode,
 *   with their change notifications; every state is read again when the app becomes active, as
 *   the user may have changed it in Settings.
 * - No in-app updates ([updater] stays null: TestFlight and the App Store update the app) and, in
 *   phase 2, no sign-in ([accounts] stays null).
 */
class IosPlatformServices(
    override val appVersion: String,
    override val deviceId: StateFlow<String?>,
    override val isDebugBuild: Boolean,
) : PlatformServices {
    private val locationState = MutableStateFlow(PermissionState.NOT_ASKED)
    private val notificationState = MutableStateFlow(PermissionState.NOT_ASKED)
    private val reduceMotionState = MutableStateFlow(UIAccessibilityIsReduceMotionEnabled())
    private val batterySaverState = MutableStateFlow(NSProcessInfo.processInfo.isLowPowerModeEnabled())

    override val locationPermission: StateFlow<PermissionState> = locationState.asStateFlow()
    override val notificationPermission: StateFlow<PermissionState> = notificationState.asStateFlow()
    override val systemReduceMotion: StateFlow<Boolean> = reduceMotionState.asStateFlow()
    override val batterySaver: StateFlow<Boolean> = batterySaverState.asStateFlow()

    private val location = LocationSource { refreshLocation() }

    init {
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        center.addObserverForName(UIAccessibilityReduceMotionStatusDidChangeNotification, null, main) { _ ->
            reduceMotionState.value = UIAccessibilityIsReduceMotionEnabled()
        }
        center.addObserverForName(NSProcessInfoPowerStateDidChangeNotification, null, main) { _ ->
            batterySaverState.value = NSProcessInfo.processInfo.isLowPowerModeEnabled()
        }
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ -> refresh() }
        refresh()
    }

    /** Re-reads every state (the user may have changed them in Settings). */
    fun refresh() {
        refreshLocation()
        reduceMotionState.value = UIAccessibilityIsReduceMotionEnabled()
        batterySaverState.value = NSProcessInfo.processInfo.isLowPowerModeEnabled()
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
            val state = notificationPermissionState(settings?.authorizationStatus)
            NSOperationQueue.mainQueue.addOperationWithBlock { notificationState.value = state }
        }
    }

    private fun refreshLocation() {
        locationState.value = locationPermissionState(location.authorizationStatus())
    }

    // ---- Location

    override suspend fun requestLocationPermission(): PermissionState = withContext(Dispatchers.Main) {
        if (locationState.value == PermissionState.NOT_ASKED) location.requestWhenInUse()
        refreshLocation()
        locationState.value
    }

    override suspend fun currentLocation(): LatLng? = withContext(Dispatchers.Main) {
        if (locationState.value != PermissionState.GRANTED) return@withContext null
        val known = location.lastKnown()
        // A fix from the last two minutes is good enough for "where am I".
        if (known != null && known.ageSeconds() < FRESH_SECONDS) return@withContext known.toLatLng()
        val fix = withTimeoutOrNull(LOCATION_TIMEOUT_MS) { location.requestOne() }
        // Nothing new in time: an older fix still beats "could not find where you are".
        (fix ?: known?.takeIf { it.ageSeconds() < USABLE_SECONDS })?.toLatLng()
    }

    override suspend fun currentFix(nowMs: Long): LocationFix? = withContext(Dispatchers.Main) {
        if (locationState.value != PermissionState.GRANTED) return@withContext null
        // Following a journey needs a fix from the last half minute: a train covers a kilometre in one.
        val fresh = location.lastKnown()?.takeIf { it.ageSeconds() < FOLLOW_FRESH_SECONDS }
        val fix: CLLocation = fresh ?: withTimeoutOrNull(LOCATION_TIMEOUT_MS) { location.requestOne() } ?: return@withContext null
        // When the fix was taken, on the same clock as nowMs (the phone's wall clock may differ).
        val takenMs = nowMs - (fix.ageSeconds() * 1000).toLong()
        LocationFix(
            fix.toLatLng(),
            takenMs,
            // Negative values mean "not known" in Core Location.
            accuracyM = fix.horizontalAccuracy.takeIf { it >= 0 },
            speedMps = fix.speed.takeIf { it >= 0 },
            bearingDeg = fix.course.takeIf { it >= 0 && fix.speed > 0 },
        )
    }

    // ---- Notifications

    override suspend fun requestNotificationPermission(): PermissionState {
        if (notificationState.value == PermissionState.NOT_ASKED) {
            suspendCancellableCoroutine { cont ->
                UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
                    UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
                ) { _, _ -> if (cont.isActive) cont.resume(Unit) }
            }
        }
        val state = suspendCancellableCoroutine { cont ->
            UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { settings ->
                if (cont.isActive) cont.resume(notificationPermissionState(settings?.authorizationStatus))
            }
        }
        withContext(Dispatchers.Main) { notificationState.value = state }
        return state
    }

    /** The app's page in Settings > Notifications. */
    override fun openNotificationSettings() {
        open(NSURL.URLWithString(UIApplicationOpenNotificationSettingsURLString))
    }

    // ---- Links

    override fun openUrl(url: String) {
        val nsUrl = NSURL.URLWithString(url) ?: return
        if (nsUrl.scheme != "https" && nsUrl.scheme != "http") return
        open(nsUrl)
    }

    override val usesAppleMaps: Boolean get() = true

    private fun open(url: NSURL?) {
        if (url == null) return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any>(), null)
    }

    companion object {
        private const val LOCATION_TIMEOUT_MS = 20_000L
        private const val FRESH_SECONDS = 2 * 60.0
        private const val FOLLOW_FRESH_SECONDS = 30.0
        private const val USABLE_SECONDS = 15 * 60.0

        /** "0.1.0 (12)" from the bundle's `CFBundleShortVersionString` and `CFBundleVersion`. */
        fun bundleVersion(): String {
            val info = NSBundle.mainBundle.infoDictionary
            val short = info?.get("CFBundleShortVersionString") as? String ?: "0.1.0"
            val build = info?.get("CFBundleVersion") as? String ?: "1"
            return "$short ($build)"
        }

        internal fun locationPermissionState(status: CLAuthorizationStatus): PermissionState = when (status) {
            kCLAuthorizationStatusAuthorizedWhenInUse, kCLAuthorizationStatusAuthorizedAlways -> PermissionState.GRANTED
            kCLAuthorizationStatusNotDetermined -> PermissionState.NOT_ASKED
            // Denied, or restricted (parental controls): only Settings can change it.
            else -> PermissionState.DENIED
        }

        internal fun notificationPermissionState(status: Long?): PermissionState = when (status) {
            UNAuthorizationStatusNotDetermined, null -> PermissionState.NOT_ASKED
            UNAuthorizationStatusDenied -> PermissionState.DENIED
            // Authorised, provisional or ephemeral: notifications are delivered.
            else -> PermissionState.GRANTED
        }
    }
}

/**
 * One `CLLocationManager` and its delegate, used on the main thread only. [onAuthorization] runs
 * whenever the authorisation changes (the prompt closed, or Settings changed it).
 */
private class LocationSource(private val onAuthorization: () -> Unit) {
    private val manager = CLLocationManager()
    private var authorizationWaiter: CompletableDeferred<Unit>? = null
    private val fixWaiters = mutableListOf<CompletableDeferred<CLLocation?>>()

    private val delegate = object : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            onAuthorization()
            // The first callback comes straight after the delegate is set, before any prompt.
            if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) {
                authorizationWaiter?.complete(Unit)
                authorizationWaiter = null
            }
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            finish(didUpdateLocations.lastOrNull() as? CLLocation)
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            finish(null)
        }
    }

    init {
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.delegate = delegate
    }

    fun authorizationStatus(): CLAuthorizationStatus = manager.authorizationStatus

    suspend fun requestWhenInUse() {
        if (manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) return
        val waiter = CompletableDeferred<Unit>()
        authorizationWaiter = waiter
        manager.requestWhenInUseAuthorization()
        waiter.await()
    }

    fun lastKnown(): CLLocation? = manager.location

    /** One new fix (`requestLocation`), or null if Core Location gives up. */
    suspend fun requestOne(): CLLocation? {
        val waiter = CompletableDeferred<CLLocation?>()
        fixWaiters += waiter
        if (fixWaiters.size == 1) manager.requestLocation()
        return try {
            waiter.await()
        } finally {
            fixWaiters.remove(waiter)
        }
    }

    private fun finish(location: CLLocation?) {
        val waiting = fixWaiters.toList()
        fixWaiters.clear()
        waiting.forEach { it.complete(location) }
    }
}

private fun CLLocation.toLatLng(): LatLng = coordinate.useContents { LatLng(latitude, longitude) }

private fun CLLocation.ageSeconds(): Double = NSDate().timeIntervalSinceDate(timestamp)
