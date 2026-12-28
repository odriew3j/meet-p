package io.github.odriew3j.meetp.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.odriew3j.meetp.BuildConfig
import io.github.odriew3j.meetp.R
import io.github.odriew3j.meetp.domain.model.Screen
import io.github.odriew3j.meetp.ui.screens.JoinScreen
import io.github.odriew3j.meetp.ui.screens.MeetingScreen
import io.github.odriew3j.meetp.ui.theme.MeetPTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MeetingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Allow opening a room directly from an invite link (?room=CODE).
        intent?.data?.getQueryParameter("room")?.let { roomFromLink ->
            viewModel.onRoomCodeChanged(roomFromLink)
        }

        setContent {
            MeetPTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                var showMicRationale by remember { mutableStateOf(false) }
                val videoFrames by viewModel.videoFrames.collectAsStateWithLifecycle()
                var showCamRationale by remember { mutableStateOf(false) }
                val screenShareLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult(),
                ) { result ->
                    val data = result.data
                    if (result.resultCode == RESULT_OK && data != null) {
                        viewModel.onScreenShareConsent(result.resultCode, data)
                    }
                }
                val camPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) viewModel.onEnableCamera()
                }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    if (granted) {
                        viewModel.onEnableMicAfterPermission()
                    } else {
                        viewModel.onMicPermissionDenied()
                    }
                }

                // Stores require accepting the rules before any user content is shared.
                val consent = remember { getSharedPreferences("meetp_consent", Context.MODE_PRIVATE) }
                var showTerms by remember { mutableStateOf(false) }
                var showNotifRationale by remember { mutableStateOf(false) }
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    // The notification is optional, so join whatever the answer is.
                    viewModel.onJoinClicked()
                }
                val joinAfterTerms: () -> Unit = {
                    val askNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !consent.getBoolean(KEY_NOTIF_ASKED, false) &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    if (askNotifications) showNotifRationale = true else viewModel.onJoinClicked()
                }

                when (state.screen) {
                    Screen.JOIN -> JoinScreen(
                        state = state,
                        onServerUrlChanged = viewModel::onServerUrlChanged,
                        onDisplayNameChanged = viewModel::onDisplayNameChanged,
                        onRoomCodeChanged = viewModel::onRoomCodeChanged,
                        onJoinClicked = {
                            if (consent.getBoolean(KEY_TERMS_ACCEPTED, false)) {
                                joinAfterTerms()
                            } else {
                                showTerms = true
                            }
                        },
                        onDismissError = viewModel::onClearError,
                        onOpenPrivacyPolicy = ::openPrivacyPolicy,
                    )

                    Screen.MEETING -> MeetingScreen(
                        state = state,
                        videoFrames = videoFrames,
                        onToggleMic = {
                            if (state.localMicEnabled) {
                                viewModel.onToggleMicOff()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    viewModel.onEnableMicAfterPermission()
                                } else {
                                    showMicRationale = true
                                }
                            }
                        },
                        onCycleAudioRoute = viewModel::onCycleAudioRoute,
                        onToggleCam = {
                            if (state.localCamEnabled) {
                                viewModel.onDisableCamera()
                            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                                == PackageManager.PERMISSION_GRANTED
                            ) {
                                viewModel.onEnableCamera()
                            } else {
                                showCamRationale = true
                            }
                        },
                        onSwitchCamera = viewModel::onSwitchCamera,
                        onToggleShare = {
                            if (state.isLocalSharing) {
                                viewModel.onStopShare()
                            } else {
                                // Android requires fresh consent for every capture session.
                                val manager = getSystemService(MediaProjectionManager::class.java)
                                screenShareLauncher.launch(manager.createScreenCaptureIntent())
                            }
                        },
                        onOpenChat = { viewModel.onSetChatOpen(true) },
                        onCloseChat = { viewModel.onSetChatOpen(false) },
                        onChatDraftChanged = viewModel::onChatDraftChanged,
                        onSendChat = viewModel::onSendChat,
                        onCopyRoomCode = ::copyRoomCode,
                        onShareRoomInvite = ::shareRoomInvite,
                        onToggleLocalMute = viewModel::onToggleLocalMute,
                        onToggleLocalHide = viewModel::onToggleLocalHide,
                        onShowAllHidden = viewModel::onShowAllHidden,
                        onReportParticipant = { target ->
                            openReportEmail(target, state.activeRoomCode)
                        },
                        onDismissError = viewModel::onClearError,
                        onConfirmLeave = viewModel::onLeaveClicked,
                    )
                }

                if (showTerms) {
                    AlertDialog(
                        onDismissRequest = { showTerms = false },
                        title = { Text(stringResource(R.string.terms_title)) },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                Text(stringResource(R.string.terms_body))
                                TextButton(onClick = ::openPrivacyPolicy) {
                                    Text(stringResource(R.string.terms_privacy))
                                }
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showTerms = false }) {
                                Text(stringResource(R.string.terms_decline))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showTerms = false
                                    consent.edit().putBoolean(KEY_TERMS_ACCEPTED, true).apply()
                                    joinAfterTerms()
                                },
                            ) {
                                Text(stringResource(R.string.terms_accept))
                            }
                        },
                    )
                }

                if (showNotifRationale) {
                    AlertDialog(
                        onDismissRequest = { showNotifRationale = false },
                        title = { Text(stringResource(R.string.perm_notif_title)) },
                        text = { Text(stringResource(R.string.perm_notif_body)) },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showNotifRationale = false
                                    consent.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
                                    viewModel.onJoinClicked()
                                },
                            ) {
                                Text(stringResource(R.string.perm_not_now))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showNotifRationale = false
                                    consent.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                            ) {
                                Text(stringResource(R.string.perm_continue))
                            }
                        },
                    )
                }

                if (showCamRationale) {
                    AlertDialog(
                        onDismissRequest = { showCamRationale = false },
                        title = { Text(stringResource(R.string.perm_cam_title)) },
                        text = { Text(stringResource(R.string.perm_cam_body)) },
                        dismissButton = {
                            TextButton(onClick = { showCamRationale = false }) {
                                Text(stringResource(R.string.perm_not_now))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showCamRationale = false
                                    camPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                            ) {
                                Text(stringResource(R.string.perm_continue))
                            }
                        },
                    )
                }

                if (showMicRationale) {
                    AlertDialog(
                        onDismissRequest = { showMicRationale = false },
                        title = { Text(stringResource(R.string.perm_mic_title)) },
                        text = { Text(stringResource(R.string.perm_mic_body)) },
                        dismissButton = {
                            TextButton(onClick = { showMicRationale = false }) {
                                Text(stringResource(R.string.perm_not_now))
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showMicRationale = false
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                            ) {
                                Text(stringResource(R.string.perm_continue))
                            }
                        },
                    )
                }
            }
        }
    }

    private companion object {
        const val KEY_TERMS_ACCEPTED = "terms_accepted_v1"
        const val KEY_NOTIF_ASKED = "notifications_asked"
    }

    private fun copyRoomCode(roomCode: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Meet-P room code", roomCode))
    }

    private fun shareRoomInvite(roomCode: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, getString(R.string.share_invite_text, roomCode))
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.action_share_invite)))
    }

    private fun openPrivacyPolicy() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.PRIVACY_POLICY_URL)))
        }
    }

    private fun openReportEmail(participantName: String, roomCode: String) {
        val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${BuildConfig.SUPPORT_EMAIL}")
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.report_email_subject, roomCode))
            putExtra(
                Intent.EXTRA_TEXT,
                getString(R.string.report_email_body, participantName, roomCode),
            )
        }
        runCatching { startActivity(mailIntent) }
    }
}
