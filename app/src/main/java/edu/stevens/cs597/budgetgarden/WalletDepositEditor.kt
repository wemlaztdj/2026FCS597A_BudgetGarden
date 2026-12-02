package edu.stevens.cs597.budgetgarden

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.graphics.Rect
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnLayout
import edu.stevens.cs597.budgetgarden.data.BudgetTransaction
import edu.stevens.cs597.budgetgarden.data.WalletDepositChangedException
import edu.stevens.cs597.budgetgarden.data.WalletDepositInsufficientFundsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class WalletDepositEditor(
    private val page: View,
    private val gardenApp: GardenBudgetApp,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit
) {
    private var editorOpen = false

    fun open(transactionId: Long) {
        if (editorOpen) return
        editorOpen = true

        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val deposit = gardenApp.dao.getTransaction(transactionId)
                    ?: throw WalletDepositChangedException()
                val wallet = deposit.toBudgetId?.let { gardenApp.dao.getBudget(it) }
                if (deposit.fromBudgetId != null ||
                    wallet == null || wallet.type != "WALLET" || wallet.isArchived
                ) {
                    throw WalletDepositChangedException()
                }

                if (page.isAttachedToWindow) {
                    showEditor(deposit, wallet.name)
                } else {
                    editorOpen = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WalletDepositEditor", "Could not open deposit", e)
                editorOpen = false
                Toast.makeText(page.context, R.string.deposit_load_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showEditor(deposit: BudgetTransaction, walletName: String) {
        val context = ContextThemeWrapper(page.context, R.style.ThemeOverlay_Budgetgarden_Goal)
        val form = LayoutInflater.from(context).inflate(R.layout.dialog_edit_wallet_deposit, null)
        val amountInput = form.findViewById<EditText>(R.id.deposit_amount_input)
        val memoInput = form.findViewById<EditText>(R.id.deposit_memo_input)
        val dateButton = form.findViewById<Button>(R.id.deposit_date_button)
        val errorText = form.findViewById<TextView>(R.id.deposit_error_text)

        form.findViewById<TextView>(R.id.deposit_wallet_text).text =
            context.getString(R.string.deposit_wallet, walletName)
        amountInput.setText(BigDecimal.valueOf(deposit.amount, 2).toPlainString())
        memoInput.setText(deposit.memo)

        val zone = ZoneId.systemDefault()
        val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        val originalDate = Instant.ofEpochMilli(deposit.postDate).atZone(zone).toLocalDate()
        var selectedDate = originalDate
        dateButton.text = dateFormatter.format(selectedDate)

        val scheduled = deposit.postDate > System.currentTimeMillis()
        val removalLabel = if (scheduled) R.string.deposit_remove_scheduled else R.string.deposit_remove_posted
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.deposit_edit)
            .setView(form)
            .setPositiveButton(R.string.save_changes, null)
            .setNegativeButton(R.string.deposit_close_editor, null)
            .setNeutralButton(removalLabel, null)
            .create()
        dialog.setCanceledOnTouchOutside(false)

        var childDialog: DialogInterface? = null
        val detachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit

            override fun onViewDetachedFromWindow(view: View) {
                dialog.dismiss()
            }
        }
        page.addOnAttachStateChangeListener(detachListener)
        dialog.setOnDismissListener {
            childDialog?.dismiss()
            page.removeOnAttachStateChangeListener(detachListener)
            editorOpen = false
        }
        dialog.show()

        val saveButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
        val removeButton = dialog.getButton(DialogInterface.BUTTON_NEUTRAL)
        val closeButton = dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
        val controls = listOf(amountInput, memoInput, dateButton, saveButton, removeButton, closeButton)

        fun submit(removing: Boolean, successMessage: Int, change: suspend () -> Unit) {
            if (!saveButton.isEnabled) return
            errorText.visibility = View.GONE
            controls.forEach { it.isEnabled = false }
            dialog.setCancelable(false)

            scope.launch {
                try {
                    change()
                    Toast.makeText(context, successMessage, Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    onChanged()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = when (e) {
                        is WalletDepositChangedException -> R.string.deposit_changed
                        is WalletDepositInsufficientFundsException ->
                            if (removing) R.string.deposit_remove_insufficient else R.string.deposit_edit_insufficient
                        else -> {
                            Log.e("WalletDepositEditor", "Could not save deposit correction", e)
                            if (removing) R.string.deposit_remove_failed else R.string.deposit_save_failed
                        }
                    }
                    errorText.setText(message)
                    errorText.visibility = View.VISIBLE
                    errorText.doOnLayout {
                        it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height))
                    }
                    closeButton.isEnabled = true
                    dialog.setCancelable(true)
                    if (e !is WalletDepositChangedException) controls.forEach { it.isEnabled = true }
                }
            }
        }

        dateButton.setOnClickListener {
            val picker = DatePickerDialog(
                context,
                { _, year, month, day ->
                    selectedDate = LocalDate.of(year, month + 1, day)
                    dateButton.text = dateFormatter.format(selectedDate)
                },
                selectedDate.year,
                selectedDate.monthValue - 1,
                selectedDate.dayOfMonth
            )
            childDialog = picker
            picker.setOnDismissListener { childDialog = null }
            picker.show()
        }

        saveButton.setOnClickListener {
            amountInput.error = null
            val cents = SpendFunds.parseCents(amountInput.text.toString().trim())
            if (cents == null) {
                amountInput.error = context.getString(R.string.wallet_amount_invalid)
                amountInput.requestFocus()
                return@setOnClickListener
            }
            val postDate = if (selectedDate == originalDate) deposit.postDate else {
                selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
            }
            val memo = memoInput.text.toString()
            val now = System.currentTimeMillis()
            val message = when {
                scheduled && postDate <= now -> R.string.deposit_moved_recent
                !scheduled && postDate > now -> R.string.deposit_moved_scheduled
                else -> R.string.deposit_saved
            }
            submit(removing = false, successMessage = message) {
                gardenApp.repository.updateWalletDeposit(deposit, cents, postDate, memo)
            }
        }

        removeButton.setOnClickListener {
            val amount = NumberFormat.getCurrencyInstance(Locale.US)
                .format(BigDecimal.valueOf(deposit.amount, 2))
            val confirmationMessage = if (scheduled) {
                context.getString(
                    R.string.deposit_confirm_cancel, amount, walletName, dateFormatter.format(originalDate)
                )
            } else {
                context.getString(R.string.deposit_confirm_delete, amount, walletName)
            }
            val confirmation = AlertDialog.Builder(context)
                .setTitle(removalLabel)
                .setMessage(confirmationMessage)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(removalLabel) { _, _ ->
                    val message = if (scheduled) R.string.deposit_canceled else R.string.deposit_deleted
                    submit(removing = true, successMessage = message) {
                        gardenApp.repository.removeWalletDeposit(deposit, scheduled)
                    }
                }
                .create()
            childDialog = confirmation
            confirmation.setOnDismissListener { childDialog = null }
            confirmation.show()
        }
    }
}
