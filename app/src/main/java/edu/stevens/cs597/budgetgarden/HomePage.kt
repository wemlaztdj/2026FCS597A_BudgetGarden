package edu.stevens.cs597.budgetgarden

import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import edu.stevens.cs597.budgetgarden.data.Budget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

/** Created again whenever Home opens, so database values can be refreshed here. */
class HomePage(
    private val root: View,
    private val gardenApp: GardenBudgetApp,
    private val scope: CoroutineScope
) {
    fun bind(
        onNavigate: (String) -> Unit,
        onShowGuide: () -> Unit,
        onOpenGoal: (Long) -> Unit
    ) {
        root.findViewById<View>(R.id.user_guide_button).setOnClickListener { onShowGuide() }
        root.findViewById<View>(R.id.details_button).setOnClickListener { onNavigate("details") }
        root.findViewById<View>(R.id.water_delivery_button).setOnClickListener { onNavigate("water") }
        root.findViewById<View>(R.id.create_goal_button)
            .setOnClickListener {
                onNavigate("create_goal")
            }
        root.findViewById<View>(R.id.home_wallet_card)
            .setOnClickListener {
                onNavigate("wallets")
            }
        val loading = root.context.getString(R.string.balance_loading)
        renderBalances(loading, loading)

        scope.launch {
            try {
                gardenApp.awaitDatabaseReady()
                val dao = gardenApp.dao
                val now = System.currentTimeMillis()
                val totalMoney = dao.totalMoneyAt(now)
                val budgets = dao.getBudgets().filter { !it.isArchived }
                val wallets = budgets.filter { it.type == "WALLET" }
                var walletBalance = 0L
                for (wallet in wallets) {
                    walletBalance += dao.balanceAt(wallet.id, now)
                }

                renderBalances(money(totalMoney), money(walletBalance))
                val shortcutGoals = budgets
                    .filter { it.type != "WALLET" }
                    .filter { goal ->
                        val balance = dao.balanceAt(goal.id, now)
                        goal.goalAmount <= 0L || balance < goal.goalAmount
                    }
                    .sortedWith(
                        compareBy<Budget> { it.neededDate ?: Long.MAX_VALUE }
                            .thenBy { it.id }
                    )


                renderGoalShortcuts(shortcutGoals, onOpenGoal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("HomePage", "Could not load balances", e)
                val unavailable = root.context.getString(R.string.balance_unavailable)
                renderBalances(unavailable, unavailable)
                Toast.makeText(
                    root.context,
                    R.string.home_balances_failed,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun renderBalances(overallFormatted: String, leftoverFormatted: String) {
        root.findViewById<TextView>(R.id.overall_funds_text).text = overallFormatted
        root.findViewById<TextView>(R.id.leftover_funds_text).text = leftoverFormatted
    }

    private fun renderGoalShortcuts(goals: List<Budget>, onOpenGoal: (Long) -> Unit) {
        val context = root.context
        val container = root.findViewById<LinearLayout>(R.id.home_garden_container)
        val empty = root.findViewById<TextView>(R.id.home_garden_empty)
        val inflater = LayoutInflater.from(context)

        container.removeAllViews()
        goals.forEach { goal ->
            val item = inflater.inflate(R.layout.item_home_flower, container, false)
            val appearance = PlantCatalog.fromKey(goal.icon)
            item.findViewById<ImageView>(R.id.home_flower_image)
                .setImageResource(appearance.drawableRes)
            item.findViewById<TextView>(R.id.home_flower_name).text = goal.name
            item.contentDescription =
                context.getString(R.string.home_goal_shortcut_description, goal.name)
            item.setOnClickListener { onOpenGoal(goal.id) }
            container.addView(item)
        }
        empty.visibility = if (goals.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun money(cents: Long): String =
        NumberFormat.getCurrencyInstance(Locale.US)
            .format(BigDecimal.valueOf(cents, 2))
}