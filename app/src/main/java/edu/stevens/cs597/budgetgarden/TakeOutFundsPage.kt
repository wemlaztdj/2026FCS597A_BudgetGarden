package edu.stevens.cs597.budgetgarden

import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

/** Keep the withdrawal form and its database calls here, rather than MainActivity. */
class TakeOutFundsPage(
    private val root: View,
    private val gardenApp: GardenBudgetApp,
    private val scope: CoroutineScope
) {
    private data class Source(val id: Long, val label: String, val balanceCents: Long, val icon: String? = null) {
        override fun toString() = label
    }

    private data class Purpose(val label: String, val isOther: Boolean = false) {
        override fun toString() = label
    }

    fun renderAvailableFunds(formattedBalance: String) {
        root.findViewById<TextView>(R.id.available_funds_text).text =
            root.context.getString(R.string.available_funds_format, formattedBalance)
    }

    fun bind(onNavigate: (String) -> Unit, onWilt: (String, String) -> Unit) {
        val context = root.context
        val spinner = root.findViewById<Spinner>(R.id.spend_source_spinner)
        val purposeSpinner = root.findViewById<Spinner>(R.id.spend_purpose_spinner)
        val amountInput = root.findViewById<EditText>(R.id.spend_amount_input)
        val memoInput = root.findViewById<EditText>(R.id.spend_memo_input)
        val spendButton = root.findViewById<Button>(R.id.spend_button)
        val cancelButton = root.findViewById<Button>(R.id.spend_cancel_button)

        spendButton.isEnabled = false

        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val dao = gardenApp.dao
                val now = System.currentTimeMillis()
                val budgets = dao.getBudgets().filter { !it.isArchived }

                val sources = mutableListOf<Source>()
                budgets.firstOrNull { it.type == "WALLET" }?.let { wallet ->
                    sources.add(
                        Source(
                            wallet.id,
                            context.getString(R.string.spend_leftover_option),
                            dao.balanceAt(wallet.id, now)
                        )
                    )
                }
                budgets.filter { it.type != "WALLET" }.forEach { goal ->
                    val balance = dao.balanceAt(goal.id, now)
                    if (balance > 0L) {
                        sources.add(Source(goal.id, goal.name, balance, goal.icon))
                    }
                }

                val adapter = ArrayAdapter(
                    context, android.R.layout.simple_spinner_item, sources
                )
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                spinner.adapter = adapter

                fun updatePurposes(source: Source) {
                    val purposes = mutableListOf<Purpose>()
                    if (source.icon != null) purposes.add(Purpose(source.label))
                    purposes.add(Purpose(context.getString(R.string.spend_other), isOther = true))
                    purposeSpinner.adapter = ArrayAdapter(
                        context, android.R.layout.simple_spinner_item, purposes
                    ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
                }
                sources.firstOrNull()?.let(::updatePurposes)

                spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?, view: View?, position: Int, id: Long
                    ) {
                        renderAvailableFunds(money(sources[position].balanceCents))
                        updatePurposes(sources[position])
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
                spendButton.isEnabled = sources.isNotEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TakeOutFundsPage", "Could not load funds", e)
                Toast.makeText(context, R.string.spend_load_failed, Toast.LENGTH_LONG).show()
            }
        }

        cancelButton.setOnClickListener {
            amountInput.text?.clear()
            memoInput.text?.clear()
            amountInput.error = null
            onNavigate("home")
        }

        spendButton.setOnClickListener {
            amountInput.error = null
            val source = spinner.selectedItem as? Source ?: return@setOnClickListener
            val purpose = purposeSpinner.selectedItem as? Purpose ?: return@setOnClickListener
            val cents = SpendFunds.parseCents(amountInput.text.toString().trim())
            if (cents == null) {
                amountInput.error = context.getString(R.string.goal_add_funds_invalid)
                amountInput.requestFocus()
                return@setOnClickListener
            }
            val notes = memoInput.text.toString().trim()
            val memo = if (notes.isBlank()) purpose.label else "${purpose.label}: $notes"

            spendButton.isEnabled = false
            cancelButton.isEnabled = false
            scope.launch {
                when (val result = SpendFunds.spend(gardenApp, source.id, cents, memo)) {
                    is SpendResult.Success -> {
                        Toast.makeText(
                            context, R.string.spend_success, Toast.LENGTH_SHORT
                        ).show()
                        onNavigate("home")
                        if (purpose.isOther && source.icon != null) {
                            onWilt(source.icon, source.label)
                        }
                    }
                    is SpendResult.NotEnough -> {
                        amountInput.error = context.getString(
                            R.string.spend_not_enough, money(result.availableCents)
                        )
                        spendButton.isEnabled = true
                        cancelButton.isEnabled = true
                    }
                    is SpendResult.Failed -> {
                        Toast.makeText(
                            context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG
                        ).show()
                        spendButton.isEnabled = true
                        cancelButton.isEnabled = true
                    }
                }
            }
        }
    }

    private fun money(cents: Long): String =
        NumberFormat.getCurrencyInstance(Locale.US).format(BigDecimal.valueOf(cents, 2))
}
