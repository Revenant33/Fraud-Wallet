package com.fraudwallet.fraud.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.fraudwallet.fraud.client.TransactionClient;
import com.fraudwallet.fraud.service.CaseAlreadyDecidedException;
import com.fraudwallet.fraud.service.CaseNotFoundException;
import com.fraudwallet.fraud.service.ModelUnavailableException;

/** Turns errors into short, safe answers: never a stack trace, never internals. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(NotAnalystException.class)
    public ProblemDetail handleNotAnalyst(NotAnalystException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Only analysts can review cases.");
        problem.setTitle("Forbidden");
        return problem;
    }

    @ExceptionHandler(CaseNotFoundException.class)
    public ProblemDetail handleCaseNotFound(CaseNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No case matches the given identifier.");
        problem.setTitle("Case not found");
        return problem;
    }

    @ExceptionHandler(CaseAlreadyDecidedException.class)
    public ProblemDetail handleCaseAlreadyDecided(CaseAlreadyDecidedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This case was already decided.");
        problem.setTitle("Case already decided");
        problem.setProperty("code", "CASE_ALREADY_DECIDED");
        return problem;
    }

    @ExceptionHandler(TransactionClient.TransferMissingException.class)
    public ProblemDetail handleTransferMissing(TransactionClient.TransferMissingException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "The transfer of this case no longer exists.");
        problem.setTitle("Transfer not found");
        return problem;
    }

    /** transaction-service could not be reached: the case stays OPEN and the analyst can try again. */
    @ExceptionHandler(TransactionClient.TransactionUnavailableException.class)
    public ProblemDetail handleTransactionUnavailable(TransactionClient.TransactionUnavailableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The decision could not be applied right now. The case is still open: try again shortly.");
        problem.setTitle("Temporarily unavailable");
        return problem;
    }

    /** The model information could not be fetched. Scoring is not affected: only this dashboard panel is empty. */
    @ExceptionHandler(ModelUnavailableException.class)
    public ProblemDetail handleModelUnavailable(ModelUnavailableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The model information is not available right now.");
        problem.setTitle("Temporarily unavailable");
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Invalid request");
        return problem;
    }
}
