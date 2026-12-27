package io.github.fpqc.doxa.ml

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.support.common.ops.NormalizeOp
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp

@RunWith(AndroidJUnit4::class)
class LiteRtSmokeTest {
    @Test fun cpuInference() {
        runInference(Interpreter.Options().setNumThreads(1))
    }

    @Test fun gpuInferenceOnSupportedDevices() {
        CompatibilityList().use { compatibility ->
            assumeTrue("Device does not support the LiteRT GPU delegate", compatibility.isDelegateSupportedOnThisDevice)
            GpuDelegate(compatibility.bestOptionsForThisDevice).use { delegate ->
                runInference(Interpreter.Options().addDelegate(delegate))
            }
        }
    }

    private fun runInference(options: Interpreter.Options) {
        // Self-contained schema v3 fixture. One RELU on FLOAT32 [1, 2, 2, 3], no weights.
        val bytes = Base64.getDecoder().decode(
            "GAAAAFRGTDMAAA4AFAAEAAgADAAAABAADgAAAAMAAADkAAAACAAAAPwAAAABAAAAFAAAAAAADgAYAAQACAAMABAA" +
                "FAAOAAAAUAAAAEQAAAA4AAAAFAAAAAQAAAAEAAAAbWFpbgAAAAABAAAAEAAAAAAACgAMAAAABAAIAAoAAAAQAAAA" +
                "BAAAAAEAAAABAAAAAQAAAAAAAAACAAAAPAAAAAQAAADi////AAAAAUQAAAAEAAAACQAAAHJlY3RpZmllZAAWABAA" +
                "CAAAAAAADAAAAAAAAAAAAAcAFgAAAAAAAAEQAAAABAAAAAMAAAByZ2IABAAAAAEAAAACAAAAAgAAAAMAAAABAAAA" +
                "EAAAAAwADAAHAAAAAAAIAAwAAAAAAAATEwAAAAEAAAAIAAAABAAEAAQAAAA="
        )
        val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        model.put(bytes).rewind()
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.RED)
            val image = TensorImage(DataType.FLOAT32).apply { load(bitmap) }
            val input = ImageProcessor.Builder()
                .add(ResizeOp(2, 2, ResizeOp.ResizeMethod.BILINEAR))
                .add(NormalizeOp(127.5f, 127.5f))
                .build().process(image)
            val output = ByteBuffer.allocateDirect(12 * 4).order(ByteOrder.nativeOrder())
            Interpreter(model, options).use { it.run(input.buffer, output) }
            output.rewind()
            val actual = FloatArray(12)
            output.asFloatBuffer().get(actual)
            // Red normalizes to [1, -1, -1]. ReLU must zero the negative channels.
            assertArrayEquals(FloatArray(12) { if (it % 3 == 0) 1f else 0f }, actual, 0.001f)
        } finally {
            bitmap.recycle()
        }
    }
}
