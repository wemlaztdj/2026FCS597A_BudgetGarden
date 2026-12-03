package edu.stevens.cs597.budgetgarden

import android.app.Dialog
import android.os.Bundle
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Feedback shown only after a successful goal-funded expense categorized Other. */
class WiltFlowerDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val goalName = requireArguments().getString("name").orEmpty()
        val appearance = PlantCatalog.fromKey(requireArguments().getString("icon").orEmpty())
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(16))
        }
        val flower = ImageView(context).apply {
            setImageResource(PlantCatalog.wiltedDrawable(appearance.key))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.spend_wilt_description, goalName)
        }
        content.addView(flower, LinearLayout.LayoutParams(-1, dp(180)))
        content.addView(TextView(context).apply {
            text = getString(R.string.spend_wilt_message, goalName)
            textSize = 16f
            setPadding(0, dp(16), 0, 0)
        })
        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.spend_wilt_title)
            .setView(content)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }

    companion object {
        fun newInstance(icon: String, name: String) = WiltFlowerDialog().apply {
            arguments = Bundle().apply {
                putString("icon", icon)
                putString("name", name)
            }
        }
    }
}
