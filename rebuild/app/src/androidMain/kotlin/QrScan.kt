package yuedu.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScanDialog(onResult: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (granted) {
                val lifecycle = LocalLifecycleOwner.current
                val holder = remember { arrayOfNulls<ProcessCameraProvider>(1) }
                val exec = remember { Executors.newSingleThreadExecutor() }
                DisposableEffect(Unit) {
                    onDispose {
                        runCatching { holder[0]?.unbindAll() }
                        runCatching { exec.shutdown() }
                    }
                }
                AndroidView(factory = { c ->
                    val pv = PreviewView(c)
                    val fut = ProcessCameraProvider.getInstance(c)
                    fut.addListener({
                        try {
                            val provider = fut.get()
                            holder[0] = provider
                            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                            val reader = MultiFormatReader().apply {
                                setHints(mapOf(
                                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                    DecodeHintType.TRY_HARDER to true
                                ))
                            }
                            val done = AtomicBoolean(false)
                            analysis.setAnalyzer(exec) { img: ImageProxy ->
                                try {
                                    if (!done.get()) {
                                        val plane = img.planes[0]
                                        val buf = plane.buffer
                                        buf.rewind()
                                        val data = ByteArray(buf.remaining())
                                        buf.get(data)
                                        val src = PlanarYUVLuminanceSource(data, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
                                        val res = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))) }.getOrNull()
                                        if (res != null && done.compareAndSet(false, true)) {
                                            val t = res.text
                                            pv.post { onResult(t) }
                                        }
                                    }
                                } catch (_: Exception) {
                                } finally {
                                    img.close()
                                }
                            }
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        } catch (_: Exception) {
                        }
                    }, ContextCompat.getMainExecutor(c))
                    pv
                }, modifier = Modifier.fillMaxSize())
                Text("将对方「发送」界面的二维码放入画面", color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp))
            } else {
                Text("需要相机权限才能扫描二维码", color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp)) {
                Text("取消", color = Color.White)
            }
        }
    }
}
