package edu.stevens.cs597.budgetgarden

import android.app.Dialog
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** AlertDialog scrolls long instructions; DialogFragment restores it on rotation. */
class UserGuideDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.user_guide_title)
            .setMessage(R.string.user_guide_message)
            .setPositiveButton(R.string.user_guide_close, null)
            .create()

    companion object {
        const val TAG = "user_guide"
    }
}
