package io.github.tonisoler.idaxshell.notices;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Refusals as {"error": CODE}, so the calling service can tell them apart without parsing free text. */
@RestControllerAdvice(assignableTypes = MemberNoticeController.class)
class MemberNoticeExceptionHandler {
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, String>> refused(ResponseStatusException refused) {
    return ResponseEntity.status(refused.getStatusCode()).body(Map.of("error", String.valueOf(refused.getReason())));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Map<String, String>> unreadable(HttpMessageNotReadableException unreadable) {
    return ResponseEntity.badRequest().body(Map.of("error", "INVALID_NOTICE"));
  }
}
