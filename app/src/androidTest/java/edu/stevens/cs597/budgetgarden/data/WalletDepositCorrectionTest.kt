package edu.stevens.cs597.budgetgarden.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WalletDepositCorrectionTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: BudgetDao
    private lateinit var repository: BudgetRepository

    @Before
    fun openDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = database.budgetDao()
        repository = BudgetRepository(database)
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun editsMoveOneDepositBetweenListsAndBothKindsCanBeRemoved() = runBlocking {
        repository.ensureFirstWallet()
        val walletId = dao.getBudgets().single().id
        val now = System.currentTimeMillis()
        val tomorrow = now + 86_400_000L
        val id = repository.addTransaction(null, walletId, 10_000L, tomorrow, "Paycheck")
        val original = checkNotNull(dao.getTransaction(id))

        repository.updateWalletDeposit(original, 12_000L, now, "Corrected paycheck")
        val posted = checkNotNull(dao.getTransaction(id))
        assertEquals(12_000L, dao.balanceAt(walletId, now))
        assertEquals("Corrected paycheck", posted.memo)
        assertEquals(id, dao.postedTransactions(now).single().id)
        assertTrue(dao.upcomingTransactions(now).isEmpty())
        repository.removeWalletDeposit(posted, scheduled = false)
        assertNull(dao.getTransaction(id))
        assertEquals(0L, dao.balanceAt(walletId, now))

        val futureId = repository.addTransaction(null, walletId, 3_000L, tomorrow, "Bonus")
        val scheduled = checkNotNull(dao.getTransaction(futureId))
        repository.removeWalletDeposit(scheduled, scheduled = true)
        assertNull(dao.getTransaction(futureId))
        assertTrue(dao.upcomingTransactions(now).isEmpty())
    }

    @Test
    fun reductionsAndRemovalsRollBackWhenTheDepositCoversALaterTransfer() = runBlocking {
        repository.ensureFirstWallet()
        val walletId = dao.getBudgets().single().id
        val goalId = repository.createBudget(
            "Trip", "SAVINGS", "ONE_TIME", 20_000L, null, "", "plant_default"
        )
        val now = System.currentTimeMillis()
        val tomorrow = now + 86_400_000L
        val id = repository.addTransaction(null, walletId, 10_000L, now, "Paycheck")
        repository.addTransaction(walletId, goalId, 8_000L, tomorrow, "Trip funding")
        val original = checkNotNull(dao.getTransaction(id))

        val edit = runCatching {
            repository.updateWalletDeposit(original, 5_000L, now, "Reduced paycheck")
        }
        assertTrue(edit.exceptionOrNull() is WalletDepositInsufficientFundsException)
        val removal = runCatching {
            repository.removeWalletDeposit(original, scheduled = false)
        }
        assertTrue(removal.exceptionOrNull() is WalletDepositInsufficientFundsException)
        assertEquals(original, dao.getTransaction(id))
        assertEquals(2_000L, dao.balanceAt(walletId, tomorrow))
        assertEquals(8_000L, dao.balanceAt(goalId, tomorrow))
        assertEquals(10_000L, dao.totalMoneyAt(tomorrow))
    }
}
