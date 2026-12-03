package edu.stevens.cs597.budgetgarden

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class MainActivity : AppCompatActivity() {
    private var currentPage = "home"
    private val gardenApp by lazy {
        application as GardenBudgetApp
    }
    private var selectedBudgetId: Long? = null

    private var editReturnPage = "garden"

    private fun openEditBudget(budgetId: Long) {
        selectedBudgetId = budgetId
        editReturnPage = "garden"
        showPage("edit_budget")
    }
    private fun openGoalDetail(budgetId: Long) {
        selectedBudgetId = budgetId
        showPage("goal_detail")
    }
    private fun openEditFromDetail(budgetId: Long) {
        selectedBudgetId = budgetId
        editReturnPage = "goal_detail"
        showPage("edit_budget")
    }
    private var pageScope: CoroutineScope? = null
    private val createGoalViewModel by viewModels<CreatePlantGoalViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        findViewById<View>(R.id.take_out_button).setOnClickListener { showPage("withdraw") }
        findViewById<View>(R.id.home_button).setOnClickListener { showPage("home") }
        findViewById<View>(R.id.garden_button).setOnClickListener { showPage("garden") }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (currentPage) {
                    "edit_budget" -> showPage(editReturnPage)
                    "goal_detail" -> showPage("home")
                    "add_wallet" -> showPage("wallets")
                    "wallets" -> showPage("home")
                    "home" -> finish()
                    else -> showPage("home")
                }
            }
        })
        currentPage = savedInstanceState?.getString("page") ?: "home"
        selectedBudgetId = savedInstanceState
            ?.takeIf { it.containsKey("selectedBudgetId") }
            ?.getLong("selectedBudgetId")
        editReturnPage = savedInstanceState?.getString("editReturn") ?: "garden"
        showPage(currentPage)
    }


    private fun showPage(page: String) {
        if (currentPage == "create_goal" && page != "create_goal") {
            if (createGoalViewModel.isSaving) return
            createGoalViewModel.resetDraft()
        }
        pageScope?.cancel()
        val scope = CoroutineScope(
            lifecycleScope.coroutineContext +
                SupervisorJob(lifecycleScope.coroutineContext[Job])
        )
        pageScope = scope
        currentPage = page
        val layout = when (page) {
            "withdraw" -> R.layout.page_take_out
            "garden" -> R.layout.page_garden
            "details" -> R.layout.page_details
            "water" -> R.layout.page_water_delivery
            "create_goal" -> R.layout.page_create_goal
            "edit_budget" -> R.layout.page_edit_budget
            "wallets" -> R.layout.page_wallets
            "add_wallet" -> R.layout.page_add_to_wallet
            "goal_detail" -> R.layout.page_goal_detail
            else -> R.layout.page_home
        }
        val container = findViewById<FrameLayout>(R.id.page_container)
        container.removeAllViews()
        val pageView = LayoutInflater.from(this).inflate(layout, container, false)
        container.addView(pageView)
        when (page) {
            "home" -> HomePage(pageView, gardenApp, scope)
                .bind(::showPage, ::showUserGuide, ::openGoalDetail)
            "goal_detail" -> selectedBudgetId?.let { id ->
                GoalDetailPage(pageView, gardenApp, scope, id)
                    .bind(::showPage, ::openEditFromDetail)
            } ?: showPage("home")
            "edit_budget" -> selectedBudgetId?.let { budgetId ->
                EditBudgetPage(pageView, gardenApp, scope, budgetId).bind { target ->
                    showPage(if (target == "garden") editReturnPage else target)
                }
            }
            "garden" -> GardenPage(pageView, gardenApp, scope).bind(::showPage, ::openEditBudget)
            "withdraw" -> TakeOutFundsPage(pageView, gardenApp, scope).bind(::showPage) { icon, name ->
                if (!supportFragmentManager.isStateSaved) {
                    WiltFlowerDialog.newInstance(icon, name)
                        .show(supportFragmentManager, "wilt_flower")
                }
            }
            "create_goal" -> CreatePlantGoalPage(
                pageView,
                createGoalViewModel,
                scope,
                lifecycle
            ).bind(::showPage)
            "water" -> WaterDeliveryPage(
                pageView,
                gardenApp,
                scope
            ).bind()
            "details" -> RecentTransactionsPage(
                pageView,
                gardenApp,
                scope
            ).bind()
            "wallets" -> WalletsPage(
                pageView,
                gardenApp,
                scope
            ).bind(::showPage)

            "add_wallet" -> AddToWalletPage(
                pageView,
                gardenApp,
                scope
            ).bind(::showPage)
        }
        val selectedId = when (page) {
            "withdraw" -> R.id.take_out_button
            "garden" -> R.id.garden_button
            else -> R.id.home_button
        }
        listOf(R.id.take_out_button, R.id.home_button, R.id.garden_button).forEach { id ->
            findViewById<View>(id).apply {
                isSelected = id == selectedId
                val labelId = when (id) {
                    R.id.take_out_button -> R.id.take_out_label
                    R.id.home_button -> R.id.home_label
                    else -> R.id.garden_label
                }
                findViewById<TextView>(labelId).setTypeface(null, if (isSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                alpha = 1f
            }
        }
    }

    private fun showUserGuide() {
        if (!supportFragmentManager.isStateSaved &&
            supportFragmentManager.findFragmentByTag(UserGuideDialog.TAG) == null
        ) {
            UserGuideDialog().showNow(supportFragmentManager, UserGuideDialog.TAG)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", currentPage)
        outState.putString("editReturn", editReturnPage)
        selectedBudgetId?.let {
            outState.putLong("selectedBudgetId", it)
        }
        super.onSaveInstanceState(outState)
    }
}
