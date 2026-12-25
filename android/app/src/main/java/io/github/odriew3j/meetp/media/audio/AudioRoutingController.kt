package io.github.odriew3j.meetp.media.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.odriew3j.meetp.domain.model.AudioOutputRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates call audio mode (`MODE_IN_COMMUNICATION`), audio focus, interruptions,
 * and output device routing (speaker, earpiece, wired headset, Bluetooth).
 */
@Singleton
class AudioRoutingController @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var savedMode: Int = AudioManager.MODE_NORMAL
    private var savedSpeakerOn: Boolean = false
    private var focusRequest: AudioFocusRequest? = null
    private var active = false
    private var onFocusChanged: ((Boolean) -> Unit)? = null

    private val _availableRoutes = MutableStateFlow(listOf(AudioOutputRoute.SPEAKER))
    val availableRoutes: StateFlow<List<AudioOutputRoute>> = _availableRoutes.asStateFlow()

    private val _currentRoute = MutableStateFlow(AudioOutputRoute.SPEAKER)
    val currentRoute: StateFlow<AudioOutputRoute> = _currentRoute.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> onFocusChanged?.invoke(true)
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> onFocusChanged?.invoke(false)
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (active) refreshRoutes()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (active) refreshRoutes()
        }
    }

    private val commDeviceListener: AudioManager.OnCommunicationDeviceChangedListener? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AudioManager.OnCommunicationDeviceChangedListener { device ->
                device?.let { _currentRoute.value = mapDeviceToRoute(it) }
            }
        } else {
            null
        }

    @Suppress("DEPRECATION")
    fun activate(onAudioFocusChanged: (Boolean) -> Unit) {
        if (active) return
        active = true
        onFocusChanged = onAudioFocusChanged
        savedMode = audioManager.mode
        savedSpeakerOn = audioManager.isSpeakerphoneOn

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(focusListener, mainHandler)
            .build()
        focusRequest = req
        val granted = audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        onAudioFocusChanged(granted)

        runCatching { audioManager.mode = AudioManager.MODE_IN_COMMUNICATION }
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commDeviceListener?.let { listener ->
                runCatching {
                    audioManager.addOnCommunicationDeviceChangedListener(
                        { it.run() },
                        listener,
                    )
                }
            }
        }

        refreshRoutes()
        // Default meetings to speaker when no headset/Bluetooth is connected.
        val preferred = when {
            _availableRoutes.value.contains(AudioOutputRoute.BLUETOOTH) -> AudioOutputRoute.BLUETOOTH
            _availableRoutes.value.contains(AudioOutputRoute.HEADSET) -> AudioOutputRoute.HEADSET
            else -> AudioOutputRoute.SPEAKER
        }
        selectRoute(preferred)
    }

    @Suppress("DEPRECATION")
    fun selectRoute(route: AudioOutputRoute) {
        if (!active) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val match = audioManager.availableCommunicationDevices.firstOrNull {
                mapDeviceToRoute(it) == route
            }
            if (match != null) {
                runCatching { audioManager.setCommunicationDevice(match) }
                _currentRoute.value = route
            }
        } else {
            when (route) {
                AudioOutputRoute.SPEAKER -> {
                    runCatching { audioManager.stopBluetoothSco() }
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = true
                }
                AudioOutputRoute.EARPIECE, AudioOutputRoute.HEADSET -> {
                    runCatching { audioManager.stopBluetoothSco() }
                    audioManager.isBluetoothScoOn = false
                    audioManager.isSpeakerphoneOn = false
                }
                AudioOutputRoute.BLUETOOTH -> {
                    audioManager.isSpeakerphoneOn = false
                    runCatching { audioManager.startBluetoothSco() }
                    audioManager.isBluetoothScoOn = true
                }
            }
            _currentRoute.value = route
        }
    }

    fun cycleRoute(): AudioOutputRoute {
        val routes = _availableRoutes.value
        if (routes.size <= 1) return _currentRoute.value
        val idx = routes.indexOf(_currentRoute.value)
        val next = routes[(idx + 1) % routes.size]
        selectRoute(next)
        return next
    }

    @Suppress("DEPRECATION")
    fun release() {
        if (!active) return
        active = false
        onFocusChanged = null

        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commDeviceListener?.let {
                runCatching { audioManager.removeOnCommunicationDeviceChangedListener(it) }
            }
            runCatching { audioManager.clearCommunicationDevice() }
        } else {
            runCatching { audioManager.stopBluetoothSco() }
            audioManager.isBluetoothScoOn = false
            audioManager.isSpeakerphoneOn = savedSpeakerOn
        }
        runCatching { audioManager.mode = savedMode }
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    private fun refreshRoutes() {
        val routes = LinkedHashSet<AudioOutputRoute>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices.forEach { device ->
                routes += mapDeviceToRoute(device)
            }
        } else {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).forEach { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> routes += AudioOutputRoute.SPEAKER
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> routes += AudioOutputRoute.EARPIECE
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    -> routes += AudioOutputRoute.HEADSET
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    -> routes += AudioOutputRoute.BLUETOOTH
                }
            }
        }
        if (routes.isEmpty()) routes += AudioOutputRoute.SPEAKER
        _availableRoutes.value = routes.toList()
        if (!_availableRoutes.value.contains(_currentRoute.value)) {
            _currentRoute.value = _availableRoutes.value.first()
        }
    }

    private fun mapDeviceToRoute(device: AudioDeviceInfo): AudioOutputRoute = when (device.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> AudioOutputRoute.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        -> AudioOutputRoute.HEADSET
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioOutputRoute.EARPIECE
        else -> AudioOutputRoute.SPEAKER
    }
}
