package io.github.fpqc.doxa.epubreader;

import ai.onnxruntime.*;
import android.os.Bundle;
import android.os.Debug;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class NeuralCostTest {
    private static double elapsed(long start) {
        return (System.nanoTime() - start) / 1e6;
    }

    private static void infer(OrtEnvironment env, OrtSession session, ByteBuffer data) throws Exception {
        try (var tensor = OnnxTensor.createTensor(env, data, new long[]{1, data.capacity()}, OnnxJavaType.UINT8);
             var result = session.run(Collections.singletonMap("input", tensor))) {
            var output = ((OnnxTensor) result.get(0)).getFloatBuffer();
            assertEquals(data.capacity() * 2, output.remaining());
        }
    }

    @Test public void measure() throws Exception {
        var runner = InstrumentationRegistry.getInstrumentation();
        var log = new StringBuilder();
        long before = Debug.getPss();
        long start = System.nanoTime();
        byte[] model;
        try (var stream = runner.getContext().getAssets().open("split.onnx")) {
            model = stream.readAllBytes();
        }
        var env = OrtEnvironment.getEnvironment();
        try (var options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            try (var session = env.createSession(model, options)) {
                log.append(" setupMs=").append(elapsed(start));
                long loaded = Debug.getPss();
                for (int n : new int[]{128, 256, 500}) {
                    var input = ByteBuffer.allocateDirect(n);
                    var text = "We met St. John at dawn. He waved. ".repeat(16);
                    input.position(5);
                    input.put(text.getBytes(StandardCharsets.UTF_8), 0, n - 10);
                    input.rewind();
                    start = System.nanoTime();
                    infer(env, session, input);
                    log.append(" bytes=").append(n).append(" firstMs=").append(elapsed(start));
                    for (int i = 0; i < 10; i++) infer(env, session, input);
                    double[] samples = new double[100];
                    for (int i = 0; i < samples.length; i++) {
                        start = System.nanoTime();
                        infer(env, session, input);
                        samples[i] = elapsed(start);
                    }
                    Arrays.sort(samples);
                    log.append(" p50=").append(samples[49]).append(" p95=").append(samples[94]);
                }
                log.append(" pssKiB=").append(before).append(",").append(loaded).append(",").append(Debug.getPss());
            }
        }
        Bundle result = new Bundle();
        result.putString("cost", log.toString());
        runner.sendStatus(0, result);
    }
}
