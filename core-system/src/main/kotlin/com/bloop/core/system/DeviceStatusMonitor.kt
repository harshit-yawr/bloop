package com.bloop.core.system

import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Monitors battery/charging, screen state, Bluetooth accessories, and executes safe Quick Tool actions
 * (torch, DND/ringer, rotation lock, volume, brightness, system panels, app launches).
 */
class DeviceStatusMonitor(
    private val context: Context,
    private val eventBus: IslandEventBus,
    private val onScreenChanged: (Boolean) -> Unit
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val notifMgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val cameraMgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var torchCameraId: String? = null
    private var registered = false
    private var lastCharging = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            intent ?: return
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBattery(intent)
                Intent.ACTION_SCREEN_OFF -> {
                    eventBus.clearTransientOnScreenOff()
                    onScreenChanged(false)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val locked = isKeyguardLocked()
                    eventBus.updateDevice { it.copy(isScreenOn = true, isLocked = locked) }
                    onScreenChanged(true)
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    eventBus.updateDevice { it.copy(powerSaveMode = power.isPowerSaveMode) }
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    eventBus.updateDevice { it.copy(ringerMode = audio.ringerMode) }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val name = safeBtName(intent) ?: "Bluetooth device"
                    eventBus.updateDevice {
                        it.copy(
                            bluetoothBannerText = "$name connected",
                            bluetoothBannerUntilMs = System.currentTimeMillis() + 3500L,
                            audioOutputLabel = detectAudioOutputLabel()
                        )
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val name = safeBtName(intent) ?: "Bluetooth device"
                    eventBus.updateDevice {
                        it.copy(
                            bluetoothBannerText = "$name disconnected",
                            bluetoothBannerUntilMs = System.currentTimeMillis() + 2600L,
                            audioOutputLabel = detectAudioOutputLabel()
                        )
                    }
                }
            }
        }
    }

    fun start() {
        if (registered) return
        torchCameraId = findTorchCameraId()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        val stickyBattery = ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
        stickyBattery?.let { handleBattery(it) }
        syncCurrentDeviceSnapshot()
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    // Some lock screens finish dismissing after the screen-on broadcast.
    fun refreshScreenState() {
        val interactive = power.isInteractive
        val locked = isKeyguardLocked()
        val current = eventBus.state.value.device
        if (current.isScreenOn != interactive || current.isLocked != locked) {
            eventBus.updateDevice { it.copy(isScreenOn = interactive, isLocked = locked) }
        }
    }

    fun syncCurrentDeviceSnapshot() {
        val volMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val vol = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / volMax).coerceIn(0, 100)
        val bri = runCatching {
            (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255).coerceIn(0, 100)
        }.getOrDefault(50)
        val rotLock = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 0
        }.getOrDefault(false)
        eventBus.updateDevice {
            it.copy(
                volumePercent = vol,
                brightnessPercent = bri,
                rotationLocked = rotLock,
                ringerMode = audio.ringerMode,
                powerSaveMode = power.isPowerSaveMode,
                isScreenOn = power.isInteractive,
                isLocked = isKeyguardLocked(),
                audioOutputLabel = detectAudioOutputLabel()
            )
        }
    }

    private fun detectAudioOutputLabel(): String = runCatching {
        val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        when {
            outs.any {
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER
            } -> "BT"
            outs.any {
                it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
            } -> "Phones"
            outs.any { it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET } -> "USB"
            else -> "Audio"
        }
    }.getOrDefault("Audio")

    private fun handleBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else 50
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val justPlugged = charging && !lastCharging
        lastCharging = charging
        eventBus.updateDevice {
            it.copy(
                batteryPercent = pct,
                isCharging = charging,
                temperatureC = tempC,
                lastChargeBurstMs = when {
                    justPlugged -> System.currentTimeMillis()
                    !charging -> 0L
                    else -> it.lastChargeBurstMs
                }
            )
        }
    }

    fun toggleTorch(): Boolean {
        val id = torchCameraId ?: findTorchCameraId()?.also { torchCameraId = it } ?: return false
        val next = !eventBus.state.value.device.torchOn
        return runCatching {
            cameraMgr.setTorchMode(id, next)
            eventBus.updateDevice { it.copy(torchOn = next) }
            true
        }.getOrDefault(false)
    }

    fun cycleRingerMode() {
        val cur = audio.ringerMode
        val next = when (cur) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        val canSilence = notifMgr.isNotificationPolicyAccessGranted
        if (next == AudioManager.RINGER_MODE_SILENT && !canSilence) {
            val i = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(i) }
            return
        }
        runCatching {
            audio.ringerMode = next
            eventBus.updateDevice { it.copy(ringerMode = next) }
        }
    }

    fun toggleRotationLock(): Boolean {
        if (!Settings.System.canWrite(context)) {
            openWriteSettings()
            return false
        }
        val nextLocked = !eventBus.state.value.device.rotationLocked
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (nextLocked) 0 else 1
            )
            eventBus.updateDevice { it.copy(rotationLocked = nextLocked) }
            true
        }.getOrDefault(false)
    }

    fun setVolumePercent(percent: Int) {
        val p = percent.coerceIn(0, 100)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (p * max / 100f).toInt().coerceIn(0, max)
        runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            eventBus.updateDevice { it.copy(volumePercent = p) }
        }
    }

    fun setBrightnessPercent(percent: Int): Boolean {
        if (!Settings.System.canWrite(context)) {
            openWriteSettings()
            return false
        }
        val p = percent.coerceIn(5, 100)
        return runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (p * 255 / 100f).toInt().coerceIn(10, 255))
            eventBus.updateDevice { it.copy(brightnessPercent = p) }
            true
        }.getOrDefault(false)
    }

    fun openSystemPanel(action: String) {
        val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(i) }
    }

    fun launchPackage(pkg: String): Boolean {
        val i = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(i); true }.getOrDefault(false)
    }

    private fun openWriteSettings() {
        val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = android.net.Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(i) }
    }

    private fun isKeyguardLocked(): Boolean = runCatching {
        (context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
    }.getOrDefault(false)

    private fun findTorchCameraId(): String? = runCatching {
        cameraMgr.cameraIdList.firstOrNull { id ->
            cameraMgr.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    private fun safeBtName(intent: Intent): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        dev?.name?.takeIf { it.isNotBlank() }
    }.getOrNull()
}
