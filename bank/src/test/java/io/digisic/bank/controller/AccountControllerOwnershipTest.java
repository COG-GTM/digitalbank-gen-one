package io.digisic.bank.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import io.digisic.bank.exception.RestForbiddenException;
import io.digisic.bank.model.Account;
import io.digisic.bank.model.security.Users;
import io.digisic.bank.service.AccountService;
import io.digisic.bank.service.UserService;

/**
 * Kestrel Bank RACM-01 (KB-AC-02): API ownership checks compare ids by value and
 * treat a missing co-owner as "not a co-owner" (403, not 500).
 */
public class AccountControllerOwnershipTest {

	private static final String USERNAME = "owner@example.test";

	private AccountController controller;
	private Users authUser;

	@BeforeEach
	public void setUp() {
		controller = new AccountController();
		controller.accountService = mock(AccountService.class);
		controller.userService = mock(UserService.class);

		// Ids above the Long cache range (-128..127) are distinct objects: '==' would fail here
		authUser = userWithId(1000L);
		when(controller.userService.findByUsername(USERNAME)).thenReturn(authUser);
		when(controller.userService.hasRole(any(Users.class), anyString())).thenReturn(false);

		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(USERNAME, null));
	}

	@AfterEach
	public void tearDown() {
		SecurityContextHolder.clearContext();
	}

	private static Users userWithId(long id) {
		Users user = new Users();
		user.setId(Long.valueOf(id));
		return user;
	}

	private Account individualAccount(Long accountId, Users owner) {
		Account account = new Account();
		account.setId(accountId);
		account.setOwner(owner);
		when(controller.accountService.getAccountById(accountId)).thenReturn(account);
		return account;
	}

	@Test
	public void ownerWithLargeIdIsAllowed() {
		Account account = individualAccount(5L, userWithId(1000L));

		assertEquals(HttpStatus.OK, controller.getAccount(5L).getStatusCode());
		assertEquals(account, controller.getAccount(5L).getBody());
	}

	@Test
	public void coOwnerWithLargeIdIsAllowed() {
		Account account = individualAccount(6L, userWithId(2000L));
		account.setCoowner(userWithId(1000L));

		assertEquals(HttpStatus.OK, controller.getAccount(6L).getStatusCode());
	}

	@Test
	public void nonOwnerOfIndividualAccountIsForbiddenNotNullPointer() {
		individualAccount(7L, userWithId(2000L));

		assertThrows(RestForbiddenException.class, () -> controller.getAccount(7L));
		assertThrows(RestForbiddenException.class, () -> controller.updateAccount(7L, "x"));
		assertThrows(RestForbiddenException.class, () -> controller.getAccountTransactions(7L));
	}
}
