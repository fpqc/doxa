package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.fpqc.doxa.shared.MobileExternalOpenAction
import io.github.fpqc.doxa.shared.ExternalDocumentOpenMode
import io.github.fpqc.doxa.shared.mobileExternalOpenAction
import timber.log.Timber

const val EXTRA_TEMPORARY_EXTERNAL_OPEN = "com.aryan.reader.extra.TEMPORARY_EXTERNAL_OPEN"

object ExternalFileOpenRouteDecider {
    private const val URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or
        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

    fun shouldOpenTemporary(externalFileBehavior: String?): Boolean {
        return mobileExternalOpenAction(externalFileBehavior) == MobileExternalOpenAction.OPEN_TEMPORARY
    }

    fun shouldOpenTemporarily(
        externalFileBehavior: String?,
        openMode: ExternalDocumentOpenMode,
    ): Boolean {
        return openMode == ExternalDocumentOpenMode.OPEN_SINGLE &&
            shouldOpenTemporary(externalFileBehavior)
    }

    /**
     * Returns the normalized open mode for an external document intent. VIEW
     * retains its historical direct-data fallback when a provider omits or
     * lies about metadata; SEND intents are accepted only after shared
     * normalization succeeds.
     */
    fun openModeForIntent(sourceIntent: Intent, context: Context? = null): ExternalDocumentOpenMode? {
        // A lone VIEW data URI always takes the single route, including the fallback.
        // Leave provider queries to the importer in this common case.
        if (sourceIntent.action == Intent.ACTION_VIEW && sourceIntent.data != null &&
            sourceIntent.clipData == null && !sourceIntent.hasExtra(Intent.EXTRA_STREAM)
        ) return ExternalDocumentOpenMode.OPEN_SINGLE
        val normalizedMode = ExternalDocumentIntentMapper
            .map(sourceIntent, context)
            ?.request
            ?.openMode
        if (normalizedMode != null) return normalizedMode

        return if (sourceIntent.action == Intent.ACTION_VIEW && sourceIntent.data != null) {
            ExternalDocumentOpenMode.OPEN_SINGLE
        } else {
            null
        }
    }

    fun targetActivityClass(externalFileBehavior: String?): Class<out Activity> {
        return if (shouldOpenTemporary(externalFileBehavior)) {
            TemporaryExternalFileActivity::class.java
        } else {
            MainActivity::class.java
        }
    }

    fun flagsForInternalForward(sourceFlags: Int): Int {
        // Forward only the URI grants. Anything else the sender set describes
        // the sender's own task (CLEAR_TOP, RESET_TASK_IF_NEEDED,
        // EXCLUDE_FROM_RECENTS, ...) and would be applied to our activity.
        // NEW_TASK is re-added explicitly so the reader lands in Episteme's
        // task by intent rather than relying on MainActivity's singleTask
        // launch mode implying it.
        //
        // This is not what keeps the reader visible in Recents: Recents decides
        // that from the base intent of the task the activity ends up in, so the
        // two external-open activities declare their own taskAffinity. See
        // AndroidManifest.xml.
        return (sourceFlags and URI_GRANT_FLAGS) or Intent.FLAG_ACTIVITY_NEW_TASK
    }
}

class ExternalFileOpenRouterActivity : ComponentActivity() {
    private var routing: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        routeExternalOpen(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeExternalOpen(intent)
    }

    private fun routeExternalOpen(source: Intent) {
        routing?.cancel()
        routing = lifecycleScope.launch {
            try {
                val mode = withContext(Dispatchers.IO) {
                    ExternalFileOpenRouteDecider.openModeForIntent(source, this@ExternalFileOpenRouterActivity)
                }
                if (mode != null && !isFinishing) routeIntent(source, mode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: RuntimeException) {
                Timber.w(failure, "External open failed")
                Toast.makeText(this@ExternalFileOpenRouterActivity, R.string.error_external_open_failed, Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    private fun routeIntent(sourceIntent: Intent, openMode: ExternalDocumentOpenMode) {
        val prefs = getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
        val behavior = prefs.getString("external_file_behavior", "ASK")
        val shouldOpenTemporarily = ExternalFileOpenRouteDecider.shouldOpenTemporarily(behavior, openMode)
        val targetIntent = Intent(sourceIntent).apply {
            flags = ExternalFileOpenRouteDecider.flagsForInternalForward(sourceIntent.flags)
            setClass(
                this@ExternalFileOpenRouterActivity,
                if (shouldOpenTemporarily) {
                    TemporaryExternalFileActivity::class.java
                } else {
                    MainActivity::class.java
                }
            )
            if (shouldOpenTemporarily) {
                putExtra(EXTRA_TEMPORARY_EXTERNAL_OPEN, true)
                addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            }
        }
        startActivity(targetIntent)
    }
}

class TemporaryExternalFileActivity : MainActivity()
