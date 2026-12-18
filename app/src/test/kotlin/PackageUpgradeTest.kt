package io.github.fpqc.doxa

import androidx.work.WorkerParameters
import io.github.fpqc.doxa.paginatedreader.*
import io.mockk.mockk
import kotlinx.serialization.ExperimentalSerializationApi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PackageUpgradeTest {
    @Test fun queuedWorkUsesOnlyKnownLegacyNames() {
        val factory = UpgradeWorkerFactory()
        val params = mockk<WorkerParameters>(relaxed = true)
        val context = RuntimeEnvironment.getApplication()
        val names = listOf(
            "CloudBookDeleteWorker",
            "CloudFolderSyncWorker",
            "FolderAnnotationExportWorker",
            "FolderSyncWorker",
            "MetadataExtractionWorker",
            "data.SyncWorker",
            "feedback.FeedbackWorker",
            "paginatedreader.data.BookProcessingWorker",
            "pdf.ReflowWorker",
            "search.GlobalSearchIndexWorker",
        )
        for (name in names) {
            val worker = factory.createWorker(context, "com.aryan.reader.$name", params)
            assertEquals("io.github.fpqc.doxa.$name", worker?.javaClass?.name)
            assertNull(factory.createWorker(context, "io.github.fpqc.doxa.$name", params))
        }
        assertNull(factory.createWorker(context, "com.aryan.reader.Unrelated", params))
    }

    @Test fun rememberedPlaybackServicesSurviveUpgrade() {
        assertEquals(MediaButtonRouting.AUDIOBOOK_SERVICE_CLASS_NAME,
            resolveMediaButtonTargetServiceClassName("com.aryan.reader.audiobook.AudiobookPlaybackService"))
        assertEquals(MediaButtonRouting.MEDIA_OVERLAY_SERVICE_CLASS_NAME,
            resolveMediaButtonTargetServiceClassName("com.aryan.reader.mediaoverlay.MediaOverlayPlaybackService"))
        assertEquals(MediaButtonRouting.TTS_SERVICE_CLASS_NAME,
            resolveMediaButtonTargetServiceClassName("com.aryan.reader.Unrelated"))
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun oldPolymorphicBlockTagsStillDecode() {
        val types = listOf(
            SemanticParagraph::class to SemanticParagraph.serializer(),
            SemanticHeader::class to SemanticHeader.serializer(),
            SemanticListItem::class to SemanticListItem.serializer(),
            SemanticList::class to SemanticList.serializer(),
            SemanticImage::class to SemanticImage.serializer(),
            SemanticMath::class to SemanticMath.serializer(),
            SemanticSpacer::class to SemanticSpacer.serializer(),
            SemanticTable::class to SemanticTable.serializer(),
            SemanticFlexContainer::class to SemanticFlexContainer.serializer(),
            SemanticWrappingBlock::class to SemanticWrappingBlock.serializer(),
            ParagraphBlock::class to ParagraphBlock.serializer(),
            ImageBlock::class to ImageBlock.serializer(),
            HeaderBlock::class to HeaderBlock.serializer(),
            SpacerBlock::class to SpacerBlock.serializer(),
            QuoteBlock::class to QuoteBlock.serializer(),
            ListItemBlock::class to ListItemBlock.serializer(),
            TableBlock::class to TableBlock.serializer(),
            MathBlock::class to MathBlock.serializer(),
            WrappingContentBlock::class to WrappingContentBlock.serializer(),
            FlexContainerBlock::class to FlexContainerBlock.serializer(),
            ChantUnitBlock::class to ChantUnitBlock.serializer(),
            ChantScoreBlock::class to ChantScoreBlock.serializer(),
        )
        for ((type, serializer) in types) {
            assertEquals("com.aryan.reader.paginatedreader.${type.simpleName}", serializer.descriptor.serialName)
        }
    }
}
