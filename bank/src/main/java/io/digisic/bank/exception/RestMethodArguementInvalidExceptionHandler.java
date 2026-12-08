package io.digisic.bank.exception;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.digisic.bank.util.Messages;

/*
 * Custom error handler for field validation so we can return all base
 * field validation errors defined at the Entity level in one error
 * response.
 */

@RestControllerAdvice(basePackages = "io.digisic.bank.controller")
public class RestMethodArguementInvalidExceptionHandler {


	@ResponseStatus(HttpStatus.BAD_REQUEST)
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public List<String> handleValidationExceptions(MethodArgumentNotValidException ex) {
		return ex.getBindingResult()
			.getAllErrors().stream()
			.map(ObjectError::getDefaultMessage)
			.collect(Collectors.toList());

	}

	@ResponseStatus(HttpStatus.CONFLICT)
	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	public List<String> handleConcurrentUpdate(ObjectOptimisticLockingFailureException ex) {
		return Collections.singletonList(Messages.USER_UPDATE_CONFLICT);
	}


}
