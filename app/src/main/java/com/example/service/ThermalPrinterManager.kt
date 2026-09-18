package com.example.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import com.gainscha.sdk2.ConnectionListener
import com.gainscha.sdk2.Printer
import com.gainscha.sdk2.PrinterFinder
import com.gainscha.sdk2.model.BluetoothPrinterDevice
import com.gainscha.sdk2.model.PrinterDevice
import com.gainscha.sdk2.model.SerialPortPrinterDevice
import com.gainscha.sdk2.model.UsbAccessoryPrinterDevice
import com.gainscha.sdk2.model.UsbPrinterDevice
import com.gainscha.sdk2.model.WifiPrinterDevice
import com.gainscha.sdk2.ConnectType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

object ThermalPrinterManager {
    private const val TAG = "ThermalPrinterManager"
    private val scope = CoroutineScope(Dispatchers.IO)
    private val printMutex = Mutex()

    private val _connectionState = MutableStateFlow("未连接")
    val connectionState: StateFlow<String> = _connectionState.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _discoveredPrinters = MutableStateFlow<List<PrinterDevice>>(emptyList())
    val discoveredPrinters: StateFlow<List<PrinterDevice>> = _discoveredPrinters.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isPrinting = MutableStateFlow(false)
    val isPrinting: StateFlow<Boolean> = _isPrinting.asStateFlow()

    private var currentPrinter: Printer? = null
    private var printerFinder: PrinterFinder? = null

    init {
        Printer.addConnectionListener(object : ConnectionListener {
            override fun onPrinterConnected(printer: Printer) {
                if (_connectionState.value == "已连接") return
                Log.i(TAG, "Printer connected: ${printer.printerDevice?.printerName}")
                currentPrinter = printer
                _connectionState.value = "已连接"
                _connectedDeviceName.value = printer.printerDevice?.printerName ?: "热敏打印机"
                
                // Automatically send continuous paper command (GAP 0) upon connection
                sendContinuousPaperCommand()
            }

            override fun onPrinterConnectFail(printer: Printer) {
                if (_connectionState.value == "连接失败") return
                Log.e(TAG, "Printer connection failed")
                currentPrinter = null
                _connectionState.value = "连接失败"
                _connectedDeviceName.value = null
            }

            override fun onPrinterDisconnect(printer: Printer) {
                if (_connectionState.value == "未连接") return
                Log.w(TAG, "Printer disconnected")
                currentPrinter = null
                _connectionState.value = "未连接"
                _connectedDeviceName.value = null
            }
        })
        
        // Auto-search and connect to USB printer on startup
        searchPrinters(ConnectType.USB_DEVICE)
    }

    fun isConnected(): Boolean {
        return currentPrinter?.isConnected == true
    }

    private fun sendContinuousPaperCommand() {
        val printer = currentPrinter ?: return
        scope.launch {
            try {
                val tspl = com.gainscha.sdk2.command.Tspl()
                tspl.addGap(0) // GAP 0,0 disables gap detection for continuous paper
                printer.print(tspl.bytes)
                Log.i(TAG, "Sent TSPL GAP 0 command to configure continuous paper mode.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send TSPL GAP 0 command", e)
            }
        }
    }

    fun searchPrinters(connectType: ConnectType? = ConnectType.USB_DEVICE) {
        _isSearching.value = true
        _discoveredPrinters.value = emptyList()
        val foundList = mutableListOf<PrinterDevice>()

        printerFinder = PrinterFinder()
        val listener = object : PrinterFinder.SearchPrinterResultListener {
            override fun onSearchBluetoothPrinter(device: BluetoothPrinterDevice?) {
                device?.let { addDevice(it, foundList) }
            }

            override fun onSearchUsbPrinter(device: UsbPrinterDevice?) {
                device?.let { addDevice(it, foundList) }
            }

            override fun onSearchUsbPrinter(device: UsbAccessoryPrinterDevice?) {
                device?.let { addDevice(it, foundList) }
            }

            override fun onSearchNetworkPrinter(device: WifiPrinterDevice?) {
                device?.let { addDevice(it, foundList) }
            }

            override fun onSearchSerialPortPrinter(device: SerialPortPrinterDevice?) {
                device?.let { addDevice(it, foundList) }
            }

            override fun onSearchCompleted() {
                _isSearching.value = false
            }
        }

        if (connectType != null) {
            printerFinder?.searchPrinters(connectType, listener)
        } else {
            printerFinder?.searchPrinters(listener)
        }
    }

    private fun addDevice(device: PrinterDevice, list: MutableList<PrinterDevice>) {
        if (list.none { it.printerName == device.printerName }) {
            list.add(device)
            _discoveredPrinters.value = list.toList()

            // Auto connect if it is a USB printer and we are not connected/connecting
            if ((device is UsbPrinterDevice || device is UsbAccessoryPrinterDevice) &&
                !isConnected() &&
                _connectionState.value == "未连接"
            ) {
                Log.i(TAG, "Auto-connecting to discovered USB printer: ${device.printerName}")
                connect(device)
            }
        }
    }

    fun stopSearch() {
        printerFinder?.stopSearchDevice()
        _isSearching.value = false
    }

    fun connect(device: PrinterDevice) {
        if (_connectionState.value == "正在连接..." || _connectionState.value == "已连接") {
            Log.w(TAG, "Already connecting or connected, ignoring connect request for: ${device.printerName}")
            return
        }
        _connectionState.value = "正在连接..."
        scope.launch {
            try {
                Printer.connect(device)
            } catch (e: Exception) {
                Log.e(TAG, "Connect error", e)
                _connectionState.value = "连接失败: ${e.message}"
            }
        }
    }

    fun disconnect() {
        scope.launch {
            try {
                currentPrinter?.disconnect()
                currentPrinter = null
                _connectionState.value = "未连接"
                _connectedDeviceName.value = null
            } catch (e: Exception) {
                Log.e(TAG, "Disconnect error", e)
            }
        }
    }

    fun printSelfTest() {
        val printer = currentPrinter
        if (printer == null || !printer.isConnected) {
            Log.w(TAG, "printSelfTest: Printer not connected!")
            return
        }
        scope.launch {
            try {
                printer.printSelfTestPage(com.gainscha.sdk2.model.Instruction.ESC)
            } catch (e: Exception) {
                Log.e(TAG, "printSelfTest: Failed", e)
            }
        }
    }

    /**
     * Prints a bitmap image using ESC/POS raster bit image commands.
     * @param originalBitmap Image bitmap to print.
     * @param targetWidthDots Target print width in dots (default 384 dots for 58mm paper).
     */
    fun printDrawingImage(
        originalBitmap: Bitmap,
        targetWidthDots: Int = 384,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val printer = currentPrinter
        if (printer == null || !printer.isConnected) {
            onError("热敏打印机未连接，请先在设置中连接打印机")
            return
        }

        scope.launch {
            if (_isPrinting.value) {
                withContext(Dispatchers.Main) { onError("打印机正在忙碌，请稍后再试") }
                return@launch
            }
            
            _isPrinting.value = true
            try {
                printMutex.withLock {
                    val bwBitmap = processBitmapForThermalPrint(originalBitmap, targetWidthDots)
                    
                    // Format print job entirely in native TSPL (Label Printer Protocol)
                    val tspl = com.gainscha.sdk2.command.Tspl()
                    
                    // 1. Calculate label size in mm (Gainscha standard: 8 dots = 1 mm)
                    val widthMm = bwBitmap.width / 8
                    val heightMm = bwBitmap.height / 8
                    tspl.addSize(widthMm, heightMm)
                    
                    // 2. Set gap to 0 for continuous media
                    tspl.addGap(0)
                    
                    // 3. Clear buffer
                    tspl.addCls()
                    
                    // 4. Draw the high-contrast bitmap natively at coordinate (0, 0)
                    tspl.addBitmap(0, 0, bwBitmap, bwBitmap.width, com.gainscha.sdk2.command.Tspl.BITMAP_MODE.OVERWRITE, false)
                    
                    // 5. Print 1 copy
                    tspl.addPrint(1)

                    // 6. Send native TSPL print data to the printer
                    printer.print(tspl.bytes)
                    Log.i(TAG, "Drawing printed successfully via native TSPL commands.")
                    withContext(Dispatchers.Main) {
                        onSuccess()
                    }
                }
            } catch (e: IOException) {
                Log.e(TAG, "Printing failed", e)
                withContext(Dispatchers.Main) { onError("打印失败: ${e.message}") }
            } catch (e: Exception) {
                Log.e(TAG, "Error formatting print job", e)
                withContext(Dispatchers.Main) { onError("绘图预处理失败: ${e.message}") }
            } finally {
                _isPrinting.value = false
            }
        }
    }

    /**
     * Converts bitmap to grayscale 1-bit high-contrast black-and-white for thermal printer.
     */
    private fun processBitmapForThermalPrint(src: Bitmap, maxWidthDots: Int): Bitmap {
        val scale = maxWidthDots.toFloat() / src.width.toFloat()
        val newHeight = Math.max(1, (src.height * scale).toInt())
        val resized = Bitmap.createScaledBitmap(src, maxWidthDots, newHeight, true)

        val bwBitmap = Bitmap.createBitmap(resized.width, resized.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bwBitmap)
        val paint = Paint()

        val cm = ColorMatrix().apply { setSaturation(0f) }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(resized, 0f, 0f, paint)

        // Apply thresholding for crisp line art
        val width = bwBitmap.width
        val height = bwBitmap.height
        val pixels = IntArray(width * height)
        bwBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            val bw = if (gray < 160) Color.BLACK else Color.WHITE
            pixels[i] = bw
        }

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }
}
