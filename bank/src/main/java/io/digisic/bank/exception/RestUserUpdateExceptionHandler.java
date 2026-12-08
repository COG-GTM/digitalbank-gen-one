package io.digisic.bank.exception;

import java.util.Collections;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.digisic.bank.util.Messages;

/*
 * REST-only handler so a concurrent user update returns 409 instead of a
 * server error.
 */

@RestControllerAdvice(annotations = RestController.class)
public class RestUserUpdateExceptionHandler {

	@ResponseStatus(HttpStatus.CONFLICT)
	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	public List<String> handleConcurrentUpdate(ObjectOptimisticLockingFailureException ex) {
		return Collections.singletonList(Messages.USER_UPDATE_CONFLICT);
	}

}
