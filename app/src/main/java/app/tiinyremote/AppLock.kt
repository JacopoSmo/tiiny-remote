package app.tiinyremote

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Settings → Privacy and backup → App lock: Tiiny Remote asks for a fingerprint, the face or the phone's screen lock when it's
 * opened, and again after it was away longer than the chosen time. Work in the background (jobs, automations,
 * notifications) goes on while it's locked.
 */
object AppLock {
    /** True while the lock screen covers the app. */
    val locked = MutableStateFlow(false)
    private var awaySince = 0L
    private var opened = false
    /** While the unlock prompt is up (its PIN screen leaves the app for a moment) and just after: no new lock. */
    @Volatile private var prompting = false
    @Volatile private var unlockedAt = 0L

    /** Why the lock can't be turned on (no screen lock set on the phone), or null when it can. */
    fun cannot(ctx: Context): String? = when (BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Set a screen lock on the phone first (Android Settings → Security), then turn this on."
        else -> "This phone can't lock apps with its screen lock."
    }

    fun onStop() { awaySince = System.currentTimeMillis() }

    /** On coming back: locks when it's on and the app was away long enough (or is just opening). */
    fun onStart(s: AppSettings) {
        if (!s.appLock) { locked.value = false; opened = true; return }
        if (prompting || System.currentTimeMillis() - unlockedAt < 3_000) return
        val away = System.currentTimeMillis() - awaySince
        if (!opened || away >= s.lockAfter * 1000L) locked.value = true
        opened = true
    }

    /** The activity that showed the prompt: rebuilt (rotation, dark mode) while it was up, its answer never comes. */
    private var promptOwner: Int = 0

    /** The activity is going away: a prompt it showed can't answer any more, so Unlock works again. */
    fun onDestroy(activity: FragmentActivity) {
        if (prompting && promptOwner == System.identityHashCode(activity)) prompting = false
    }

    /** The phone's own unlock for one thing (an encrypted chat with App lock off); [onOk] once it's passed. */
    fun confirm(activity: FragmentActivity, title: String, onOk: () -> Unit) {
        // Counts as the app's own prompt (5.8.28): the phone's PIN screen puts the app in the background for a
        // moment, and with App lock on "At once" the app locked itself under the answer.
        prompting = true
        promptOwner = System.identityHashCode(activity)
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlockedAt = System.currentTimeMillis(); prompting = false; onOk() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    fun ask(activity: FragmentActivity) {
        if (prompting && promptOwner == System.identityHashCode(activity)) return
        prompting = true
        promptOwner = System.identityHashCode(activity)
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlockedAt = System.currentTimeMillis()
                prompting = false
                locked.value = false
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Tiiny Remote")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build(),
        )
    }
}
