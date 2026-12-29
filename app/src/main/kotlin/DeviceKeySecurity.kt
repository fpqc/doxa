package io.github.fpqc.doxa

import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties.KEY_ALGORITHM_EC
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerGrant
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only the device whose certificate owns the displayed fingerprint can report its protection. */
internal fun deviceKeySecurity(store: KeyStore, alias: String, publicData: String): String {
    val key = store.getKey(alias, null) as PrivateKey
    val actual = publicBlob(store.getCertificate(alias).publicKey)
    check(Base64.getEncoder().encodeToString(actual) == publicData)
    val info = KeyFactory.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java)
    check(info.keystoreAlias == alias && !info.isUserAuthenticationRequired)
    return sshKeySecurity(info)
}

internal fun OwnerGrant.matchesDeviceKey(device: OwnerDevice): Boolean =
    grantId == device.grantId && profileId == device.profileId && fingerprint == device.fingerprint

@Composable
internal fun DeviceKeySecurity(device: OwnerDevice?, ownerProfile: Boolean) {
    val context = LocalContext.current.applicationContext
    // Reset the displayed level immediately when a different key takes this row.
    key(device, ownerProfile) {
        val protection by produceState(safeStringResource(R.string.cl_setup_checking_keystore)) {
            value = withContext(Dispatchers.IO) {
                try {
                    val local = requireNotNull(device)
                    val level = if (ownerProfile) AndroidEnrollmentKeys(context).security(local)
                        else ReaderCredentials(context).security(local)
                    cloudText(R.string.cl_setup_protection, keyProtectionLabel(level))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    cloudText(R.string.cl_setup_protection_failed)
                }
            }
        }
        Text(protection, style = MaterialTheme.typography.bodySmall)
    }
}
