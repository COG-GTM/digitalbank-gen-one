package io.digisic.bank.exception;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import javax.validation.ConstraintViolation;
import javax.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.digisic.bank.util.Messages;

/*
 * REST-only handlers so request-parameter validation failures return 400
 * and concurrent user updates return 409 instead of a server error.
 */

@RestControllerAdvice(annotations = RestController.class)
public class RestUserUpdateExceptionHandler {

	@ResponseStatus(HttpStatus.BAD_REQUEST)
	@ExceptionHandler(ConstraintViolationException.class)
	public List<String> handleConstraintViolations(ConstraintViolationException ex) {
		return ex.getConstraintViolations().stream()
			.map(ConstraintViolation::getMessage)
			.collect(Collectors.toList());
	}

	@ResponseStatus(HttpStatus.CONFLICT)
	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	public List<String> handleConcurrentUpdate(ObjectOptimisticLockingFailureException ex) {
		return Collections.singletonList(Messages.USER_UPDATE_CONFLICT);
	}

}
