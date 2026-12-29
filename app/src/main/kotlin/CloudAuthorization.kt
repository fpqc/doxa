package io.github.fpqc.doxa

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import kotlinx.coroutines.delay

/** A screen-scoped authorization, independent of the Keystore's system authentication timer. */
internal class CloudAuthorization(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var expires = 0L
    private var background: Long? = null
    private var epoch = 0L
    private var target: SftpDestination? = null

    @Synchronized fun begin(): Long {
        lock()
        return epoch
    }

    @Synchronized fun grant(ticket: Long, endpoint: SftpDestination): Boolean {
        if (ticket != epoch || endpoint.fingerprint == null || background != null) return false
        epoch++
        target = endpoint
        expires = now() + 900_000
        return true
    }

    @Synchronized fun lock() {
        epoch++
        target = null
        expires = 0
    }

    @Synchronized fun background() { if (background == null) background = now() }
    @Synchronized fun foreground() {
        active()
        background = null
    }

    @Synchronized fun active(): Boolean {
        val time = now()
        if (time >= expires || background?.let { time - it > 90_000 } == true) {
            if (target != null) lock()
            return false
        }
        return true
    }

    @Synchronized fun authorized(endpoint: SftpDestination) = active() && target == endpoint

    @Synchronized fun guard(endpoint: SftpDestination): () -> Unit {
        val expected = epoch
        return {
            synchronized(this) {
                if (expected != epoch || !authorized(endpoint))
                    throw SetupFailure("Owner key authorization expired. Authenticate again in Cloud Library.")
            }
        }
    }
}

internal fun LibrarySftp.authenticate(activity: Activity, endpoint: SftpDestination,
                                      forReader: Boolean = false, forAdministrator: Boolean = false, forUsers: Boolean = false,
                                      forHandoff: Boolean = false, forInvitedOwner: Boolean = false,
                                      forOwnerInvite: Boolean = false, forRetirement: Boolean = false, proceed: () -> Unit) {
    fun activeScreen() = when {
        forInvitedOwner -> linking && !readers.showing && (invitedOwner.showing || invitedOwner.pending)
        forOwnerInvite -> linking && !readers.showing && users.canManage && ownerInvite.reply != null
        forRetirement -> accessPanel && !linking && !busy && !client.working
        forAdministrator -> accessPanel && administrators.showing
        forUsers -> accessPanel && users.showing
        forHandoff -> accessPanel && handoff.showing
        forReader -> linking && readers.showing && readers.ownerPanel
        else -> setup
    }
    fun failure(reason: String) {
        when {
            forInvitedOwner -> invitedOwner.authenticationError(reason)
            forOwnerInvite -> ownerInvite.authenticationError(reason)
            forAdministrator -> administrators.authenticationError(reason)
            forUsers -> users.authenticationError(reason)
            forHandoff -> handoff.authenticationError(reason)
            else -> message = reason
        }
    }
    if (!activeScreen()) return
    val fresh = forAdministrator || forHandoff || forInvitedOwner || forOwnerInvite || forRetirement
    if (!fresh && authorization.authorized(endpoint)) return proceed()
    if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
        failure("An Owner key requires a secure screen lock. Set a PIN, pattern or password in Android Settings, or link an existing library with a device key.")
        return
    }
    val ticket = authorization.begin()
    val prompt = BiometricPrompt.Builder(activity)
        .setTitle("Use the Owner key for full SSH access?")
        .setSubtitle(if (fresh) "Confirm this Owner key action" else "For this library screen only, up to 15 minutes")
        .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
        .build()
    prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            authorization.foreground()
            if (activeScreen() && !activity.isFinishing && !activity.isDestroyed && authorization.grant(ticket, endpoint)) proceed()
        }
        override fun onAuthenticationError(code: Int, text: CharSequence) {
            if (activeScreen() && code !in listOf(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED))
                failure("Android couldn’t confirm your identity. Check the screen lock and try again.")
        }
    })
}

@Composable
internal fun CloudAuthorizationLifecycle(sftp: LibrarySftp) {
    val activity = LocalActivity.current ?: return
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(sftp, owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !activity.isChangingConfigurations) sftp.authorization.background()
            if (event == Lifecycle.Event.ON_START) sftp.authorization.foreground()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (!activity.isChangingConfigurations) sftp.lockAdmin()
        }
    }
    if (sftp.setup) LaunchedEffect(sftp) {
        while (true) {
            delay(1000)
            if (!sftp.authorization.active() && sftp.remote.proposal != null && !sftp.deviceLogin && !sftp.busy)
                sftp.lockAdmin()
        }
    }
}
