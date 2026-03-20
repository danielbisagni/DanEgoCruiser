package com.com.danielbisagni.danegocruiser.modern.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.danielbisagni.danegocruiser.modern.model.ScannedDevice
import java.util.UUID

class BleManager(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onLog(message: String)
        fun onDeviceFound(device: ScannedDevice)
        fun onConnected()
        fun onDisconnected()
        fun onServicesDiscovered(services: List<BluetoothGattService>)
        fun onCharacteristicChanged(uuid: UUID, value: ByteArray)
    }

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager

    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter
    private val scanner get() = bluetoothAdapter?.bluetoothLeScanner

    private val handler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null

    private val scanStopRunnable = Runnable {
        stopScan()
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            listener.onDeviceFound(
                ScannedDevice(
                    name = device.name ?: result.scanRecord?.deviceName,
                    address = device.address
                )
            )
        }

        override fun onScanFailed(errorCode: Int) {
            listener.onLog("Scan failed: $errorCode")
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(scanMillis: Long = 10000L) {
        val bleScanner = scanner
        if (bluetoothAdapter == null || bleScanner == null) {
            listener.onLog("Bluetooth LE not available")
            return
        }

        listener.onLog("Starting BLE scan...")
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        bleScanner.startScan(null, settings, scanCallback)
        handler.postDelayed(scanStopRunnable, scanMillis)
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val bleScanner = scanner ?: return
        handler.removeCallbacks(scanStopRunnable)
        try {
            bleScanner.stopScan(scanCallback)
            listener.onLog("Scan stopped")
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String) {
        val device = bluetoothAdapter?.getRemoteDevice(address)
        if (device == null) {
            listener.onLog("Device not found for address: $address")
            return
        }

        listener.onLog("Connecting to $address ...")
        gatt = device.connectGatt(context, false, gattCallback)
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        writeCharacteristic = null
        notifyCharacteristic = null
        listener.onDisconnected()
    }

    @SuppressLint("MissingPermission")
    fun sendPacket(data: ByteArray): Boolean {
        val g = gatt ?: run {
            listener.onLog("No active GATT connection")
            return false
        }

        val ch = writeCharacteristic ?: run {
            listener.onLog("No write characteristic selected")
            return false
        }

        listener.onLog("Sending packet: ${EgoPacketBuilder.toHex(data)}")

        ch.value = data
        ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val ok = g.writeCharacteristic(ch)
        listener.onLog("writeCharacteristic result = $ok")
        return ok
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            listener.onLog("Connection state changed. status=$status newState=$newState")

            when (newState) {
                BluetoothGatt.STATE_CONNECTED -> {
                    listener.onConnected()
                    listener.onLog("Connected. Discovering services...")
                    gatt.discoverServices()
                }
                BluetoothGatt.STATE_DISCONNECTED -> {
                    listener.onDisconnected()
                    listener.onLog("Disconnected")
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val services = gatt.services ?: emptyList()
            listener.onServicesDiscovered(services)
            listener.onLog("Services discovered: ${services.size}")

            for (service in services) {
                listener.onLog("Service: ${service.uuid}")
                for (characteristic in service.characteristics) {
                    listener.onLog("  Characteristic: ${characteristic.uuid} props=${characteristic.properties}")

                    if (characteristic.uuid == EgoUuids.UUID_0002) {
                        writeCharacteristic = characteristic
                        listener.onLog("Selected write characteristic: ${characteristic.uuid}")
                    }

                    if (characteristic.uuid == EgoUuids.UUID_0003) {
                        notifyCharacteristic = characteristic
                        listener.onLog("Selected notify characteristic: ${characteristic.uuid}")
                        enableNotifications(gatt, characteristic)
                    }
                }
            }

            // Fallback if UUID roles are reversed on the actual board
            if (writeCharacteristic == null && notifyCharacteristic != null) {
                writeCharacteristic = notifyCharacteristic
                listener.onLog("Fallback: using UUID_0003 as write characteristic")
            }
            if (notifyCharacteristic == null && writeCharacteristic != null) {
                notifyCharacteristic = writeCharacteristic
                listener.onLog("Fallback: using UUID_0002 as notify characteristic")
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = characteristic.value ?: ByteArray(0)
            listener.onCharacteristicChanged(characteristic.uuid, value)
            listener.onLog("Notify ${characteristic.uuid}: ${EgoPacketBuilder.toHex(value)}")
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            listener.onLog("Characteristic write status=$status uuid=${characteristic.uuid}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ) {
        val ok = gatt.setCharacteristicNotification(characteristic, true)
        listener.onLog("setCharacteristicNotification(${characteristic.uuid}) = $ok")

        val descriptor = characteristic.descriptors.firstOrNull()
        if (descriptor != null) {
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(descriptor)
            listener.onLog("Notification descriptor write attempted")
        } else {
            listener.onLog("No descriptor found for notifications")
        }
    }
}