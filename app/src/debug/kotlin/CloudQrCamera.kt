package io.github.fpqc.doxa

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import java.io.Closeable

/** One resumed scanner, with one live session and no file-backed capture or camera intents. */
internal class CloudQrCamera(
    private val view: TextureView,
    private val deliver: (ByteArray) -> Unit,
    private val failed: () -> Unit,
) : TextureView.SurfaceTextureListener, Closeable {
    private val context = view.context
    private val worker = HandlerThread("Doxa QR").apply { start() }
    private val decode = Handler(worker.looper)
    private var camera: CameraDevice? = null
    private var preview: Surface? = null
    private var images: ImageReader? = null
    @Volatile private var closed = false
    private var nextDecode = 0L

    fun start() {
        view.surfaceTextureListener = this
        view.surfaceTexture?.let { onSurfaceTextureAvailable(it, view.width, view.height) }
    }

    private fun fail() {
        if (closed) return
        close()
        failed()
    }

    override fun close() {
        if (closed) return
        closed = true
        view.surfaceTextureListener = null
        camera?.close()
        preview?.release()
        val reader = images
        // Never invalidate an Image being read on the decode thread.
        decode.post { reader?.close() }
        worker.quitSafely()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        fail()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

    private inline fun cameraCall(block: () -> Unit) {
        if (closed) return
        try {
            block()
        } catch (_: CameraAccessException) {
            fail()
        } catch (_: RuntimeException) {
            // Camera service, permission or surface can disappear during setup.
            fail()
        }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = cameraCall {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail()
            return@cameraCall
        }
        val manager = requireNotNull(context.getSystemService(CameraManager::class.java))
        val ids = manager.cameraIdList
        val id = ids.firstOrNull {
            manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
        } ?: ids.first()
        val info = manager.getCameraCharacteristics(id)
        val map = requireNotNull(info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP])
        val choices = map.getOutputSizes(SurfaceTexture::class.java).toSet()
        val size = map.getOutputSizes(ImageFormat.YUV_420_888)
            .filter { it in choices && maxOf(it.width, it.height) <= 1920 && minOf(it.width, it.height) <= 1080 }
            .maxBy { minOf(it.width, it.height) }
        texture.setDefaultBufferSize(size.width, size.height)
        val target = Surface(texture).also { preview = it }
        val side = minOf(size.width, size.height)
        val angle = (view.display?.rotation ?: Surface.ROTATION_0) * 90f
        view.setTransform(Matrix().apply {
            // Undo the square TextureView's aspect distortion and crop the same
            // center square as the luminance reader. QR detection handles rotation.
            val portrait = (info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0) % 180 != 0
            val x = if (portrait) size.height else size.width
            val y = if (portrait) size.width else size.height
            setScale(x.toFloat() / side, y.toFloat() / side, width / 2f, height / 2f)
            postRotate(-angle, width / 2f, height / 2f)
        })
        val reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        images = reader
        reader.setOnImageAvailableListener({ source ->
            if (closed) return@setOnImageAvailableListener
            val frame = try {
                source.acquireLatestImage()?.use { image ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now < nextDecode) return@use null
                    nextDecode = now + 160L
                    val luminance = image.centerSquare(side)
                    try { CloudInviteCode.scan(luminance, side) } finally { luminance.fill(0) }
                }
            } catch (_: RuntimeException) {
                context.mainExecutor.execute { fail() }
                null
            } ?: return@setOnImageAvailableListener
            context.mainExecutor.execute {
                try {
                    if (!closed) {
                        close()
                        deliver(frame)
                    }
                } finally {
                    frame.fill(0)
                }
            }
        }, decode)
        val analysis = reader.surface
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                if (closed) {
                    device.close()
                    return
                }
                camera = device
                cameraCall { stream(device, target, analysis) }
            }
            override fun onDisconnected(device: CameraDevice) { device.close(); fail() }
            override fun onError(device: CameraDevice, error: Int) { device.close(); fail() }
        }, Handler(context.mainLooper))
    }

    private fun stream(device: CameraDevice, target: Surface, analysis: Surface) {
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(target)
            addTarget(analysis)
            // TEMPLATE_PREVIEW already selects a focus mode supported by this lens.
        }.build()
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) = cameraCall {
                session.setRepeatingRequest(request, null, null)
            }
            override fun onConfigureFailed(session: CameraCaptureSession) = fail()
        }
        device.createCaptureSession(SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(target), OutputConfiguration(analysis)),
            context.mainExecutor, callback
        ))
    }
}

private fun Image.centerSquare(side: Int): ByteArray {
    val plane = planes.first()
    val data = plane.buffer
    val offset = data.position() + (width - side) / 2 + (height - side) / 2 * plane.rowStride
    return ByteArray(side * side).also { square ->
        for (y in 0 until side) {
            data.position(offset + y * plane.rowStride)
            data.get(square, y * side, side)
        }
    }
}
