package com.danielbisagni.danegocruiser.modern

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.danielbisagni.danegocruiser.modern.ble.BleManager
import com.danielbisagni.danegocruiser.modern.ble.EgoPacketBuilder
import com.danielbisagni.danegocruiser.modern.databinding.ActivityMainBinding
import com.danielbisagni.danegocruiser.modern.model.ScannedDevice
import com.danielbisagni.danegocruiser.modern.util.PermissionHelper
import java.util.UUID

class MainActivity : AppCompatActivity(), BleManager.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var bleManager: BleManager

    private val devices = linkedMapOf<String, ScannedDevice>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val denied = result.filterValues { !it }.keys
        if (denied.isEmpty()) {
            log("Permissions granted")
            updateStatus("Ready")
        } else {
            log("Permissions denied: $denied")
            updateStatus("Permissions missing")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        bleManager = BleManager(this, this)

        requestPermissionsIfNeeded()

        binding.btnScan.setOnClickListener {
            if (hasAllPermissions()) {
                devices.clear()
                redrawDevices()
                bleManager.startScan()
                updateStatus("Scanning...")
            } else {
                requestPermissionsIfNeeded()
            }
        }

        binding.btnStopScan.setOnClickListener {
            bleManager.stopScan()
            updateStatus("Scan stopped")
        }

        binding.btnConnectFirst.setOnClickListener {
            val first = devices.values.firstOrNull()
            if (first == null) {
                log("No devices found yet")
            } else {
                bleManager.connect(first.address)
            }
        }

        binding.btnSendTestPacket.setOnClickListener {
            val packet = EgoPacketBuilder.buildTestPacket(
                controlValue = 0,
                flagA = 0,
                flagB = 0
            )
            bleManager.sendPacket(packet)
        }
    }

    private fun hasAllPermissions(): Boolean {
        return PermissionHelper.requiredPermissions().all { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissionsIfNeeded() {
        if (!hasAllPermissions()) {
            permissionLauncher.launch(PermissionHelper.requiredPermissions())
        }
    }

    private fun updateStatus(text: String) {
        binding.tvStatus.text = "Status: $text"
    }

    private fun log(message: String) {
        binding.tvLog.append("\n$message")
    }

    private fun redrawDevices() {
        val text = buildString {
            append("Devices:\n")
            if (devices.isEmpty()) {
                append("None found yet")
            } else {
                devices.values.forEach {
                    append("- ${it.name ?: "Unknown"} / ${it.address}\n")
                }
            }
        }
        binding.tvDevices.text = text
    }

    override fun onLog(message: String) {
        runOnUiThread { log(message) }
    }

    override fun onDeviceFound(device: ScannedDevice) {
        runOnUiThread {
            if (!devices.containsKey(device.address)) {
                devices[device.address] = device
                redrawDevices()
            }
        }
    }

    override fun onConnected() {
        runOnUiThread { updateStatus("Connected") }
    }

    override fun onDisconnected() {
        runOnUiThread { updateStatus("Disconnected") }
    }

    override fun onServicesDiscovered(services: List<android.bluetooth.BluetoothGattService>) {
        runOnUiThread {
            log("Discovered ${services.size} services")
        }
    }

    override fun onCharacteristicChanged(uuid: UUID, value: ByteArray) {
        runOnUiThread {
            log("Incoming [$uuid]: ${value.joinToString(" ") { "%02X".format(it) }}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bleManager.disconnect()
    }
}