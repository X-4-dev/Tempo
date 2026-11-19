package com.cappielloantonio.tempo.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.media3.common.util.UnstableApi
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.TailscaleOffNotice
import com.cappielloantonio.tempo.ui.activity.PlayerHost
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.util.TailscaleStatus
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * "Tailscale is off": the server doesn't answer because Tailscale is off (TailscaleStatus), in
 * place of the generic ServerUnreachableDialog (docs/superpowers/specs/
 * 2026-11-19-tailscale-off-alert-design.md). Open Tailscale, Continue anyway, Go to login.
 */
@OptIn(markerClass = [UnstableApi::class])
class TailscaleOffDialog : DialogFragment() {
    private val origin: Int get() = requireArguments().getInt(ARG_ORIGIN, ORIGIN_OPENING)

    /** Raised by playback stopping (not by the opening check). */
    val asksAboutPlayback: Boolean get() = origin == ORIGIN_PLAYBACK

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Raised by playback: closes once music plays again, also if that happened while away
        if (origin == ORIGIN_PLAYBACK) {
            TailscaleOffNotice.playbackStopped.observe(this) { stopped ->
                if (stopped == false) dismissAllowingStateLoss()
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val popup = MaterialAlertDialogBuilder(requireActivity())
            .setTitle(R.string.tailscale_off_title)
            .setMessage(R.string.tailscale_off_summary)
            .setPositiveButton(R.string.tailscale_off_open, null)
            .setNegativeButton(R.string.server_unreachable_dialog_positive_button, null)
            .setNeutralButton(R.string.server_unreachable_dialog_neutral_button, null)
            .create()
        popup.setCanceledOnTouchOutside(false)
        isCancelable = false
        return popup
    }

    override fun onStart() {
        super.onStart()
        val popup = dialog as AlertDialog

        popup.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            // Gone since the check (uninstalled): nothing to open, the question just closes
            TailscaleStatus.openIntent(requireContext())?.let { startActivity(it) }
            // No quiet: back in Tempo, the check runs again and asks again if Tailscale is still off
            answered()
        }
        popup.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            // The playback question reports what just happened: no quiet hour from it
            if (origin == ORIGIN_OPENING) Preferences.setServerUnreachableDatetime()
            answered()
        }
        popup.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            PlayerHost.from(activity)?.quit()
            answered()
        }
    }

    // Dismissed first, then the playback question marked answered (the notification stays): its
    // own observer then has nothing left to close
    private fun answered() {
        dismiss()
        if (origin == ORIGIN_PLAYBACK) TailscaleOffNotice.acknowledge()
    }

    companion object {
        const val TAG = "TailscaleOffDialog"
        const val ORIGIN_OPENING = 0
        const val ORIGIN_PLAYBACK = 1
        private const val ARG_ORIGIN = "origin"

        @JvmStatic
        fun newInstance(origin: Int): TailscaleOffDialog =
            TailscaleOffDialog().apply { arguments = bundleOf(ARG_ORIGIN to origin) }
    }
}
