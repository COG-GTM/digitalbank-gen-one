package io.digisic.bank.test.junit.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.digisic.bank.model.Account;
import io.digisic.bank.util.Constants;
import io.digisic.bank.model.AccountTransaction;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.AccountService;
import io.digisic.bank.service.SampleDataService;
import io.digisic.bank.service.UserService;

/**
 * Kestrel Bank RACM-01 (KB-AC-01 / KB-AC-02): money movement and account maintenance
 * must only act on accounts owned or co-owned by the signed in user.
 * Runs against the seeded sample data (jsmith / nsmith).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(SpringExtension.class)
public class AccountOwnershipControlTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private AccountService accountService;

	@Autowired
	private UserService userService;

	@Autowired
	private ObjectMapper objectMapper;

	private Users jsmith;
	private Users nsmith;
	private Account jsmithSavings;
	private Account jointChecking;
	private Account nsmithChecking;

	@BeforeEach
	public void loadSeedData() {
		jsmith = userService.findByUsername(SampleDataService.SMPL_MALE_EMAIL);
		nsmith = userService.findByUsername(SampleDataService.SMPL_FEMALE_EMAIL);

		jsmithSavings = individual(accountService.getSavingsAccounts(jsmith), jsmith);
		nsmithChecking = individual(accountService.getCheckingAccounts(nsmith), nsmith);
		jointChecking = accountService.getCheckingAccounts(jsmith).stream()
				.filter(a -> a.getCoowner() != null && Objects.equals(a.getCoowner().getId(), nsmith.getId()))
				.findFirst().orElseThrow(IllegalStateException::new);
	}

	private static Account individual(List<Account> accounts, Users owner) {
		List<Account> owned = accounts.stream()
				.filter(a -> a.getCoowner() == null && Objects.equals(a.getOwner().getId(), owner.getId()))
				.collect(Collectors.toList());
		assertEquals(1, owned.size(), "expected exactly one seeded individual account");
		return owned.get(0);
	}

	private String apiToken(Users user) throws Exception {
		String body = mvc.perform(post("/api/v1/auth")
					.param("username", user.getUsername())
					.param("password", SampleDataService.SMPL_COMMON_PASSWORD))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return objectMapper.readTree(body).get("authToken").asText();
	}

	// ---------------------------------------------------------------- Web (KB-AC-01)

	@Test
	public void webTransferFromAnotherCustomersAccountIsForbidden() throws Exception {
		BigDecimal victimBefore = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();
		BigDecimal attackerBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();

		mvc.perform(post("/account/xfer-between").with(user(jsmith.getUsername()).roles("USER"))
					.param("fromAccount", nsmithChecking.getId().toString())
					.param("toAccount", jsmithSavings.getId().toString())
					.param("amount", "50.00"))
				.andExpect(status().isForbidden())
				.andExpect(model().attributeExists("errorMsg"));

		assertEquals(victimBefore, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
		assertEquals(attackerBefore, accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance());
	}

	@Test
	public void webTransferIntoAnotherCustomersAccountIsForbidden() throws Exception {
		BigDecimal fromBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();
		BigDecimal toBefore = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/account/xfer-between").with(user(jsmith.getUsername()).roles("USER"))
					.param("fromAccount", jsmithSavings.getId().toString())
					.param("toAccount", nsmithChecking.getId().toString())
					.param("amount", "1.00"))
				.andExpect(status().isForbidden())
				.andExpect(model().attributeExists("errorMsg"));

		assertEquals(fromBefore, accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance());
		assertEquals(toBefore, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void webTransferToUnknownAccountIsForbidden() throws Exception {
		BigDecimal fromBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();

		mvc.perform(post("/account/xfer-between").with(user(jsmith.getUsername()).roles("USER"))
					.param("fromAccount", jsmithSavings.getId().toString())
					.param("toAccount", "999999")
					.param("amount", "1.00"))
				.andExpect(status().isForbidden());

		assertEquals(fromBefore, accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance());
	}

	@Test
	public void webTransferBetweenOwnAccountsStillWorks() throws Exception {
		BigDecimal fromBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();
		BigDecimal toBefore = accountService.getAccountById(jointChecking.getId()).getCurrentBalance();
		BigDecimal amount = new BigDecimal("1.00");

		mvc.perform(post("/account/xfer-between").with(user(jsmith.getUsername()).roles("USER"))
					.param("fromAccount", jsmithSavings.getId().toString())
					.param("toAccount", jointChecking.getId().toString())
					.param("amount", amount.toPlainString()))
				.andExpect(status().is3xxRedirection());

		assertEquals(0, fromBefore.subtract(amount).compareTo(accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance()));
		assertEquals(0, toBefore.add(amount).compareTo(accountService.getAccountById(jointChecking.getId()).getCurrentBalance()));
	}

	@Test
	public void webCoOwnerCanUseJointAccount() throws Exception {
		BigDecimal before = accountService.getAccountById(jointChecking.getId()).getCurrentBalance();

		mvc.perform(post("/account/deposit").with(user(nsmith.getUsername()).roles("USER"))
					.param("id", jointChecking.getId().toString())
					.param("amount", "2.00"))
				.andExpect(status().is3xxRedirection());

		assertEquals(0, before.add(new BigDecimal("2.00")).compareTo(accountService.getAccountById(jointChecking.getId()).getCurrentBalance()));
	}

	@Test
	public void webDepositToAnotherCustomersAccountIsForbidden() throws Exception {
		BigDecimal before = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/account/deposit").with(user(jsmith.getUsername()).roles("USER"))
					.param("id", nsmithChecking.getId().toString())
					.param("amount", "10.00"))
				.andExpect(status().isForbidden())
				.andExpect(model().attributeExists("errorMsg"));

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void webWithdrawFromAnotherCustomersAccountIsForbidden() throws Exception {
		BigDecimal before = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/account/withdraw").with(user(jsmith.getUsername()).roles("USER"))
					.param("id", nsmithChecking.getId().toString())
					.param("amount", "10.00"))
				.andExpect(status().isForbidden())
				.andExpect(model().attributeExists("errorMsg"));

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void webRenameOfAnotherCustomersAccountIsForbidden() throws Exception {
		String before = accountService.getAccountById(nsmithChecking.getId()).getName();

		mvc.perform(post("/account/update").with(user(jsmith.getUsername()).roles("USER"))
					.param("id", nsmithChecking.getId().toString())
					.param("newName", "Tampered"))
				.andExpect(status().isForbidden());

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getName());
	}

	@Test
	public void webRenameOfOwnAccountStillWorks() throws Exception {
		String original = accountService.getAccountById(jsmithSavings.getId()).getName();

		mvc.perform(post("/account/update").with(user(jsmith.getUsername()).roles("USER"))
					.param("id", jsmithSavings.getId().toString())
					.param("newName", "Renamed Savings"))
				.andExpect(status().isOk());

		assertEquals("Renamed Savings", accountService.getAccountById(jsmithSavings.getId()).getName());

		mvc.perform(post("/account/update").with(user(jsmith.getUsername()).roles("USER"))
					.param("id", jsmithSavings.getId().toString())
					.param("newName", original))
				.andExpect(status().isOk());
	}

	// ---------------------------------------------------------------- API (KB-AC-02)

	@Test
	public void apiNonOwnerGetsForbiddenNotServerError() throws Exception {
		mvc.perform(get("/api/v1/account/" + nsmithChecking.getId())
					.header("Authorization", "Bearer " + apiToken(jsmith)))
				.andExpect(status().isForbidden());
	}

	@Test
	public void apiNonOwnerCannotPostTransaction() throws Exception {
		BigDecimal before = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/api/v1/account/" + nsmithChecking.getId() + "/transaction")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"amount\":10.00,\"transactionTypeCode\":\"DBT\",\"description\":\"tamper\"}"))
				.andExpect(status().isForbidden());

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void webDepositCannotOverwriteAnotherCustomersBalanceViaEntityBinding() throws Exception {
		BigDecimal before = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/account/deposit").with(user(jsmith.getUsername()).roles("USER"))
					.param("account", nsmithChecking.getId().toString())
					.param("currentBalance", "999999.00")
					.param("amount", "10.00"))
				.andExpect(status().isForbidden());

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void apiOwnerCanReadOwnAccount() throws Exception {
		mvc.perform(get("/api/v1/account/" + jsmithSavings.getId())
					.header("Authorization", "Bearer " + apiToken(jsmith)))
				.andExpect(status().isOk());
	}

	@Test
	public void apiTransferFromAnotherCustomersAccountIsForbidden() throws Exception {
		BigDecimal before = accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance();

		mvc.perform(post("/api/v1/account/" + nsmithChecking.getId() + "/transfer")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"toAccountId\":" + jsmithSavings.getId() + ",\"amount\":5.00}"))
				.andExpect(status().isForbidden());

		assertEquals(before, accountService.getAccountById(nsmithChecking.getId()).getCurrentBalance());
	}

	@Test
	public void apiTransferAboveBalanceAndOverdraftIsRejected() throws Exception {
		Account from = accountService.getAccountById(jsmithSavings.getId());
		BigDecimal before = from.getCurrentBalance();
		BigDecimal overLimit = before.add(from.getAccountType().getOverdraftLimit()).add(new BigDecimal("0.01"));

		mvc.perform(post("/api/v1/account/" + jsmithSavings.getId() + "/transfer")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"toAccountId\":" + jointChecking.getId() + ",\"amount\":" + overLimit.toPlainString() + "}"))
				.andExpect(status().isNotAcceptable());

		assertEquals(before, accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance());
	}

	@Test
	public void apiTransferToSameAccountIsRejected() throws Exception {
		BigDecimal before = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();

		mvc.perform(post("/api/v1/account/" + jsmithSavings.getId() + "/transfer")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"toAccountId\":" + jsmithSavings.getId() + ",\"amount\":1.00}"))
				.andExpect(status().isBadRequest());

		assertEquals(before, accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance());
	}

	@Test
	public void apiTransferUsingOverdraftWithinLimitIsAccepted() throws Exception {
		// Seeded balances are random (possibly overdrawn); make sure the amount below is positive
		BigDecimal seeded = accountService.getAccountById(jointChecking.getId()).getCurrentBalance();
		if (seeded.signum() <= 0) {
			AccountTransaction topUp = new AccountTransaction();
			topUp.setAmount(new BigDecimal("100.00").subtract(seeded));
			topUp.setTransactionType(accountService.getTransactionTypeByCode(Constants.ACCT_TRAN_TYPE_DEPOSIT_CODE));
			accountService.creditTransaction(jointChecking, topUp);
		}
		Account from = accountService.getAccountById(jointChecking.getId());
		BigDecimal toBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();
		BigDecimal intoOverdraft = from.getCurrentBalance().add(from.getAccountType().getOverdraftLimit().divide(new BigDecimal("2")));

		mvc.perform(post("/api/v1/account/" + jointChecking.getId() + "/transfer")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"toAccountId\":" + jsmithSavings.getId() + ",\"amount\":" + intoOverdraft.toPlainString() + "}"))
				.andExpect(status().isOk());

		assertEquals(0, toBefore.add(intoOverdraft).compareTo(accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance()));
	}

	@Test
	public void apiTransferWithinLimitStillWorks() throws Exception {
		BigDecimal fromBefore = accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance();
		BigDecimal toBefore = accountService.getAccountById(jointChecking.getId()).getCurrentBalance();

		mvc.perform(post("/api/v1/account/" + jsmithSavings.getId() + "/transfer")
					.header("Authorization", "Bearer " + apiToken(jsmith))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"toAccountId\":" + jointChecking.getId() + ",\"amount\":1.00}"))
				.andExpect(status().isOk());

		assertEquals(0, fromBefore.subtract(BigDecimal.ONE).compareTo(accountService.getAccountById(jsmithSavings.getId()).getCurrentBalance()));
		assertEquals(0, toBefore.add(BigDecimal.ONE).compareTo(accountService.getAccountById(jointChecking.getId()).getCurrentBalance()));
	}

	@Test
	public void seededAccountsHaveExpectedOwnership() {
		assertNotNull(jsmithSavings);
		assertNull(nsmithChecking.getCoowner());
	}

	@Test
	public void openingFormCannotTakeOverAnotherCustomersAccount() throws Exception {
		for (String uri : new String[] {"/account/checking-add", "/account/savings-add"}) {
			mvc.perform(post(uri).with(user(jsmith.getUsername()).roles("USER"))
						.param("account", nsmithChecking.getId().toString())
						.param("name", "taken"))
					.andExpect(status().isForbidden());
		}

		Account after = accountService.getAccountById(nsmithChecking.getId());
		assertEquals(nsmith.getId(), after.getOwner().getId());
		assertEquals(nsmithChecking.getName(), after.getName());
	}

	@Test
	public void moneyMovementFormsCannotLoadAnotherCustomersTransaction() throws Exception {
		Long storedTransactionId = accountService.getLatestAccountTransaction(nsmithChecking).getId();

		for (String uri : new String[] {"/account/deposit", "/account/withdraw", "/account/xfer-between"}) {
			mvc.perform(post(uri).with(user(jsmith.getUsername()).roles("USER"))
						.param("transaction", storedTransactionId.toString())
						.param("fromAccount", jointChecking.getId().toString())
						.param("toAccount", jsmithSavings.getId().toString()))
					.andExpect(status().isForbidden())
					// rejected before the handler runs, so no form echoes the stored transaction
					.andExpect(result -> assertNotNull(result.getResolvedException()));
		}
	}
}
