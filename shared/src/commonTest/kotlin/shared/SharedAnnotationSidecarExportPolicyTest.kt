package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Guards the folder annotation sidecar export rule.
 *
 * The bug this prevents was observed in a live two-device session: a device
 * that had not yet imported its peer's annotations published a 31-byte empty
 * sidecar stamped with wall clock, moments before publishing its real payload.
 * Because the sidecar merges last-writer-wins, that empty state outranked the
 * peer's real annotations and they never arrived.
 *
 * Only a real edit can advance the timestamp. Even a prior export cannot
 * authorize an empty snapshot to clear data.
 */
class SharedAnnotationSidecarExportPolicyTest {

    private companion object {
        const val PEER_SIDECAR_TS = 1_700_000_000_000L
        const val LOCAL_ARTIFACT_TS = 1_700_000_100_000L
        const val NOW = 1_700_000_200_000L
    }

    @Test
    fun localEditIsStampedWithWallClockSoItOutranksThePeer() {
        val decision = decideSharedAnnotationSidecarExport(
            hasLocalPayload = true,
            newestLocalArtifactTimestamp = LOCAL_ARTIFACT_TS,
            priorSidecarTimestamp = PEER_SIDECAR_TS,
            now = NOW,
        )

        val plan = assertIs<SharedAnnotationSidecarExportDecision.Write>(decision).plan
        assertEquals(NOW, plan.timestamp)
        assertTrue(!plan.isClear, "a real edit must not be recorded as a clear")
    }

    @Test
    fun localEditNeverStampsBelowItsOwnArtifactTime() {
        // An import writes artifact files with the sidecar's own timestamp. If
        // the wall clock were somehow behind, regressing would let the peer win
        // and silently drop the just-imported edit on the next merge.
        val decision = decideSharedAnnotationSidecarExport(
            hasLocalPayload = true,
            newestLocalArtifactTimestamp = NOW,
            priorSidecarTimestamp = PEER_SIDECAR_TS,
            now = PEER_SIDECAR_TS,
        )

        val plan = assertIs<SharedAnnotationSidecarExportDecision.Write>(decision).plan
        assertEquals(NOW, plan.timestamp)
    }

    @Test
    fun emptySnapshotsNeverClearEvenAfterPriorExport() {
        for (prior in listOf(0L, PEER_SIDECAR_TS, Long.MAX_VALUE)) {
            assertIs<SharedAnnotationSidecarExportDecision.Skip>(
                decideSharedAnnotationSidecarExport(false, 0L, prior, NOW)
            )
        }
    }
}
