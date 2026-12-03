package edu.stevens.cs597.budgetgarden

import android.text.InputType
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

class GoalDetailPage(
    private val root: View,
    private val gardenApp: GardenBudgetApp,
    private val scope: CoroutineScope,
    private val goalId: Long
) {
    private var navigate: (String) -> Unit = {}
    private var editGoal: (Long) -> Unit = {}

    fun bind(onNavigate: (String) -> Unit, onEditGoal: (Long) -> Unit) {
        navigate = onNavigate
        editGoal = onEditGoal
        root.findViewById<View>(R.id.goal_detail_back_button).setOnClickListener {
            onNavigate("home")
        }
        loadGoal()
    }

    private fun loadGoal() {
        val context = root.context
        val container = root.findViewById<LinearLayout>(R.id.goal_detail_container)

        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val dao = gardenApp.dao
                val budget = dao.getBudget(goalId)
                if (budget == null || budget.isArchived || budget.type == "WALLET") {
                    Toast.makeText(context, R.string.goal_detail_unavailable, Toast.LENGTH_LONG).show()
                    navigate("home")
                    return@launch
                }
                val balance = dao.balanceAt(goalId, System.currentTimeMillis())
                val currency = NumberFormat.getCurrencyInstance(Locale.US)
                val percent = NumberFormat.getPercentInstance()

                val row = LayoutInflater.from(context)
                    .inflate(R.layout.item_plant_goal, container, false)

                val appearance = PlantCatalog.fromKey(budget.icon)
                row.findViewById<ImageView>(R.id.goal_plant_image).apply {
                    setImageResource(appearance.drawableRes)
                    contentDescription = context.getString(appearance.labelRes)
                }
                row.findViewById<TextView>(R.id.garden_goal_name).text = budget.name
                row.findViewById<TextView>(R.id.garden_goal_amounts).text =
                    context.getString(
                        R.string.garden_goal_amounts,
                        currency.format(BigDecimal.valueOf(balance, 2)),
                        currency.format(BigDecimal.valueOf(budget.goalAmount, 2))
                    )

                val progressText = row.findViewById<TextView>(R.id.garden_goal_progress_text)
                val progressBar = row.findViewById<ProgressBar>(R.id.garden_goal_progress_bar)
                if (budget.goalAmount > 0L) {
                    val funded = BigDecimal.valueOf(balance)
                        .divide(BigDecimal.valueOf(budget.goalAmount), 2, RoundingMode.DOWN)
                    progressText.text = context.getString(
                        R.string.garden_goal_progress, percent.format(funded)
                    )
                    progressBar.progress = funded.coerceIn(BigDecimal.ZERO, BigDecimal.ONE)
                        .movePointRight(2).toInt()
                } else {
                    progressText.setText(R.string.garden_goal_no_target)
                    progressBar.visibility = View.GONE
                }

                row.findViewById<Button>(R.id.edit_goal_button).apply {
                    contentDescription = context.getString(
                        R.string.garden_edit_goal_description, budget.name
                    )
                    setOnClickListener { editGoal(budget.id) }
                }

                val addFundsButton = row.findViewById<Button>(R.id.add_funds_button)
                if (budget.goalAmount > 0L && balance >= budget.goalAmount) {
                    addFundsButton.isEnabled = false
                    addFundsButton.setText(R.string.goal_add_funds_reached_button)
                } else {
                    addFundsButton.setOnClickListener {
                        showAmountDialog(
                            context.getString(R.string.goal_add_funds_title, budget.name),
                            R.string.goal_add_funds_confirm,
                            ::addFunds
                        )
                    }
                }

                // Same rule as the Garden page: take out / spend only when funds exist.
                val hasFunds = balance > 0L
                row.findViewById<Button>(R.id.take_out_funds_button).apply {
                    visibility = if (hasFunds) View.VISIBLE else View.GONE
                    setOnClickListener {
                        showAmountDialog(
                            context.getString(R.string.goal_take_out_title, budget.name),
                            R.string.goal_take_out_confirm,
                            ::takeOutFunds
                        )
                    }
                }
                row.findViewById<Button>(R.id.spend_funds_button).apply {
                    visibility = if (hasFunds) View.VISIBLE else View.GONE
                    setOnClickListener {
                        showAmountDialog(
                            context.getString(R.string.goal_spend_title, budget.name),
                            R.string.spend_submit,
                            ::spendFromGoal
                        )
                    }
                }

                container.removeAllViews()
                container.addView(row)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("GoalDetailPage", "Could not load goal", e)
                Toast.makeText(context, R.string.garden_load_failed, Toast.LENGTH_LONG).show()
                navigate("home")
            }
        }
    }

    private fun showAmountDialog(title: String, confirmLabel: Int, onAmount: (Long) -> Unit) {
        val context = root.context
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = context.getString(R.string.goal_add_funds_hint)
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(confirmLabel) { _, _ ->
                val cents = SpendFunds.parseCents(input.text.toString().trim())
                if (cents == null) {
                    Toast.makeText(context, R.string.goal_add_funds_invalid, Toast.LENGTH_LONG).show()
                } else {
                    onAmount(cents)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun activeWalletId(): suspend () -> Long? = {
        gardenApp.dao.getBudgets()
            .firstOrNull { it.type == "WALLET" && !it.isArchived }
            ?.id
    }

    private fun addFunds(cents: Long) {
        val context = root.context
        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val now = System.currentTimeMillis()
                val walletId = activeWalletId()()
                if (walletId == null) {
                    Toast.makeText(context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                if (gardenApp.dao.balanceAt(walletId, now) < cents) {
                    Toast.makeText(context, R.string.goal_add_funds_insufficient, Toast.LENGTH_LONG).show()
                    return@launch
                }
                gardenApp.repository.addTransaction(
                    fromId = walletId,
                    toId = goalId,
                    amount = cents,
                    postDate = now,
                    memo = "Added funds to savings goal"
                )
                Toast.makeText(context, R.string.goal_add_funds_success, Toast.LENGTH_SHORT).show()
                loadGoal()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("GoalDetailPage", "Could not add funds", e)
                Toast.makeText(context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun takeOutFunds(cents: Long) {
        val context = root.context
        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val now = System.currentTimeMillis()
                val walletId = activeWalletId()()
                if (walletId == null) {
                    Toast.makeText(context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG).show()
                    return@launch
                }
                val available = gardenApp.dao.balanceAt(goalId, now)
                if (cents > available) {
                    val formatted = NumberFormat.getCurrencyInstance(Locale.US)
                        .format(BigDecimal.valueOf(available.coerceAtLeast(0L), 2))
                    Toast.makeText(
                        context,
                        context.getString(R.string.goal_take_out_exceeds, formatted),
                        Toast.LENGTH_LONG
                    ).show()
                    loadGoal()
                    return@launch
                }
                gardenApp.repository.addTransaction(
                    fromId = goalId,
                    toId = walletId,
                    amount = cents,
                    postDate = now,
                    memo = "Took out funds from savings goal"
                )
                Toast.makeText(context, R.string.goal_take_out_success, Toast.LENGTH_SHORT).show()
                loadGoal()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("GoalDetailPage", "Could not take out funds", e)
                Toast.makeText(context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun spendFromGoal(cents: Long) {
        val context = root.context
        scope.launch {
            val memo = context.getString(R.string.spend_default_memo)
            when (val result = SpendFunds.spend(gardenApp, goalId, cents, memo)) {
                is SpendResult.Success -> {
                    Toast.makeText(context, R.string.spend_success, Toast.LENGTH_SHORT).show()
                    loadGoal()
                }
                is SpendResult.NotEnough -> {
                    val formatted = NumberFormat.getCurrencyInstance(Locale.US)
                        .format(BigDecimal.valueOf(result.availableCents, 2))
                    Toast.makeText(
                        context,
                        context.getString(R.string.spend_not_enough, formatted),
                        Toast.LENGTH_LONG
                    ).show()
                    loadGoal()
                }
                is SpendResult.Failed ->
                    Toast.makeText(context, R.string.goal_add_funds_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}