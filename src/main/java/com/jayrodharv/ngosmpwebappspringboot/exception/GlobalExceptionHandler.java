package com.jayrodharv.ngosmpwebappspringboot.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@ControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(Exception.class)
    public Object handle(Exception failure, HttpServletRequest request) {
        HttpStatus status = statusOf(failure);
        if (status.is5xxServerError()) {
            log.error("Request failed: method={} status={}", request.getMethod(), status.value(), failure);
        } else if (status == HttpStatus.FORBIDDEN) {
            log.warn("Access denied: method={}", request.getMethod());
        }
        return render(status, request, request.getRequestURI());
    }

    private HttpStatus statusOf(Exception failure) {
        if (failure instanceof AccessDeniedException) return HttpStatus.FORBIDDEN;
        if (failure instanceof ValidationException) return HttpStatus.BAD_REQUEST;
        if (failure instanceof DataAccessResourceFailureException) return HttpStatus.SERVICE_UNAVAILABLE;
        if (failure instanceof ErrorResponse error) {
            HttpStatus status = HttpStatus.resolve(error.getStatusCode().value());
            if (status != null) return status;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    // Only curated messages reach the client, never SQL, paths or exception text.
    public static Object render(HttpStatus status, HttpServletRequest request, String path) {
        String message = switch (status.value()) {
            case 400 -> "Check the information you entered and try again.";
            case 401 -> "Sign in to continue.";
            case 403 -> "You cannot perform this action. Try refreshing the page or signing in again.";
            case 404 -> "This page is unavailable or no longer exists.";
            case 409 -> "This post has changed. Reopen it before trying again.";
            case 413 -> "The upload is too large.";
            case 415 -> "This file type is not supported.";
            case 503 -> "The service is temporarily unavailable. Please try again later.";
            default -> "We couldn't complete your request. Please try again.";
        };
        Object id = request.getAttribute("requestId");
        if (path != null && (path.startsWith(request.getContextPath() + "/api/")
                || path.startsWith(request.getContextPath() + "/media/")
                || path.matches(".*/posts/[0-9]+/media(/.*)?"))) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, message);
            problem.setProperty("requestId", id);
            return ResponseEntity.status(status).body(problem);
        }
        ModelAndView page = new ModelAndView("error/generic");
        page.setStatus(status);
        page.addObject("errorType", status.getReasonPhrase());
        page.addObject("statusCode", status.value());
        page.addObject("errorMessage", message);
        page.addObject("requestId", id);
        return page;
    }
}