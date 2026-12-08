package io.digisic.bank.test.junit.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.digisic.bank.exception.RestNotAcceptableException;
import io.digisic.bank.model.Account;
import io.digisic.bank.model.AccountTransaction;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.AccountService;
import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.service.UserService;
import io.digisic.bank.util.Constants;

/**
 * Kestrel Bank RACM-01 (KB-AC-02): concurrent money movement on the same account must be
 * serialised, so balance checks cannot be raced and no update is lost.
 */
@SpringBootTest
@ExtendWith(SpringExtension.class)
public class AccountConcurrencyControlTest {

	private static final int THREADS = 8;

	private enum Outcome { POSTED, REJECTED }

	@Autowired
	private AccountService accountService;

	@Autowired
	private UserService userService;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private Users jsmith;
	private Account jointChecking;
	private Account jsmithSavings;

	@BeforeEach
	public void loadSeedData() {
		jsmith = userService.findByUsername(SampleDataService.SMPL_MALE_EMAIL);
		Users nsmith = userService.findByUsername(SampleDataService.SMPL_FEMALE_EMAIL);

		jointChecking = accountService.getCheckingAccounts(jsmith).stream()
				.filter(a -> a.getCoowner() != null && Objects.equals(a.getCoowner().getId(), nsmith.getId()))
				.findFirst().orElseThrow(IllegalStateException::new);
		jsmithSavings = accountService.getSavingsAccounts(jsmith).stream()
				.filter(a -> a.getCoowner() == null)
				.findFirst().orElseThrow(IllegalStateException::new);

		// Seeded balances are random (possibly overdrawn), so top up to at least $500
		BigDecimal seeded = balance(jointChecking);
		if (seeded.compareTo(new BigDecimal("100.00")) < 0) {
			AccountTransaction topUp = new AccountTransaction();
			topUp.setAmount(new BigDecimal("500.00").subtract(seeded));
			topUp.setTransactionType(accountService.getTransactionTypeByCode(Constants.ACCT_TRAN_TYPE_DEPOSIT_CODE));
			accountService.creditTransaction(jointChecking, topUp);
		}
	}

	private BigDecimal balance(Account account) {
		return accountService.getAccountById(account.getId()).getCurrentBalance();
	}

	private static AccountTransaction amount(BigDecimal amount) {
		AccountTransaction transaction = new AccountTransaction();
		transaction.setAmount(amount);
		return transaction;
	}

	private static List<Outcome> runConcurrently(List<Callable<Outcome>> tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Outcome>> futures = new ArrayList<>();
			for (Callable<Outcome> task : tasks) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<Outcome> outcomes = new ArrayList<>();
			for (Future<Outcome> future : futures) {
				outcomes.add(future.get(60, TimeUnit.SECONDS));
			}
			return outcomes;
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	public void concurrentTransfersCannotOverspendTheBalance() throws Exception {
		BigDecimal fromBefore = balance(jointChecking);
		BigDecimal toBefore = balance(jsmithSavings);
		BigDecimal each = fromBefore.multiply(new BigDecimal("0.3")).setScale(2, RoundingMode.DOWN);

		List<Callable<Outcome>> tasks = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			tasks.add(() -> {
				try {
					accountService.transferWithinLimit(jointChecking, jsmithSavings, amount(each), false);
					return Outcome.POSTED;
				} catch (RestNotAcceptableException e) {
					return Outcome.REJECTED;
				}
			});
		}
		List<Outcome> outcomes = runConcurrently(tasks);
		long posted = outcomes.stream().filter(Outcome.POSTED::equals).count();
		BigDecimal moved = each.multiply(BigDecimal.valueOf(posted));

		assertEquals(3, posted, "only three 30% transfers fit in the balance");
		assertEquals(0, fromBefore.subtract(moved).compareTo(balance(jointChecking)));
		assertEquals(0, toBefore.add(moved).compareTo(balance(jsmithSavings)));
		assertTrue(balance(jointChecking).signum() >= 0, "balance must never go negative");
	}

	@Test
	public void concurrentDepositsAreNotLost() throws Exception {
		BigDecimal before = balance(jsmithSavings);

		List<Callable<Outcome>> tasks = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			tasks.add(() -> {
				AccountTransaction deposit = amount(BigDecimal.ONE);
				deposit.setTransactionType(accountService.getTransactionTypeByCode(Constants.ACCT_TRAN_TYPE_DEPOSIT_CODE));
				accountService.creditTransaction(jsmithSavings, deposit);
				return Outcome.POSTED;
			});
		}
		runConcurrently(tasks);

		assertEquals(0, before.add(BigDecimal.valueOf(THREADS)).compareTo(balance(jsmithSavings)));
	}

	@Test
	public void opposingConcurrentTransfersDoNotDeadlockOrLoseUpdates() throws Exception {
		BigDecimal checkingBefore = balance(jointChecking);
		BigDecimal savingsBefore = balance(jsmithSavings);

		List<Callable<Outcome>> tasks = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			boolean outbound = i % 2 == 0;
			tasks.add(() -> {
				accountService.transferWithinLimit(outbound ? jointChecking : jsmithSavings,
						outbound ? jsmithSavings : jointChecking, amount(BigDecimal.ONE), true);
				return Outcome.POSTED;
			});
		}
		runConcurrently(tasks);

		assertEquals(0, checkingBefore.compareTo(balance(jointChecking)));
		assertEquals(0, savingsBefore.compareTo(balance(jsmithSavings)));
	}

	@Test
	public void openingDepositIsCountedOnce() {
		Account account = new Account();
		account.setName("Kestrel Bank opening deposit check");
		account.setOwner(jsmith);
		account.setOpeningBalance(new BigDecimal("100.00"));
		account.setAccountType(accountService.getAccoutTypeByCode(Constants.ACCT_CHK_STD_CODE));
		account.setOwnershipType(accountService.getOwnershipTypeIndividual());

		accountService.createNewAccount(account);

		assertEquals(0, new BigDecimal("100.00").compareTo(balance(account)));
		assertEquals(0, new BigDecimal("100.00").compareTo(accountService.getLatestAccountTransaction(account).getRunningBalance()));
	}

	@Test
	public void renameFromStaleCopyDoesNotRestoreSpentFunds() {
		BigDecimal before = balance(jointChecking);

		// Like an open-in-view request: the account is loaded, a debit commits, then the rename saves.
		new TransactionTemplate(transactionManager).execute(status -> {
			Account stale = accountService.getAccountById(jointChecking.getId());
			ExecutorService other = Executors.newSingleThreadExecutor();
			try {
				other.submit(() -> accountService.debitWithinLimit(jointChecking, amount(BigDecimal.ONE))).get(60, TimeUnit.SECONDS);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			} finally {
				other.shutdownNow();
			}
			stale.setName("Kestrel Bank joint checking");
			accountService.updateAccount(stale);
			return null;
		});

		assertEquals(0, before.subtract(BigDecimal.ONE).compareTo(balance(jointChecking)));
		assertEquals("Kestrel Bank joint checking", accountService.getAccountById(jointChecking.getId()).getName());
	}
}
