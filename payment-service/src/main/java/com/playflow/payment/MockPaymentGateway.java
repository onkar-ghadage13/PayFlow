package com.playflow.payment;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
@Component class MockPaymentGateway {
 private final long delayed,late;
 MockPaymentGateway(@Value("${app.payrescue.delayed-success-seconds:180}")long delayed,@Value("${app.payrescue.late-success-seconds:660}")long late){this.delayed=delayed;this.late=late;}
 String normalize(String s){String v=s==null||s.isBlank()?"IMMEDIATE_SUCCESS":s.trim().toUpperCase(Locale.ROOT);if(!Set.of("IMMEDIATE_SUCCESS","DELAYED_SUCCESS","DECLINE_ONCE","NO_RESPONSE","LATE_SUCCESS","IMMEDIATE_FAILURE").contains(v))throw new IllegalArgumentException("Unsupported demo gateway scenario");return v;}
 Reply submit(PaymentWorkflowService.Row p){return switch(p.scenario()){case "IMMEDIATE_SUCCESS"->new Reply("SUCCESS","Mock gateway confirmed the transfer.");case "IMMEDIATE_FAILURE"->new Reply("FAILED","Mock gateway confirmed failure.");case "DECLINE_ONCE"->p.attempts()<=1?new Reply("DECLINED_RETRYABLE","Gateway explicitly declined the first request without settlement."):new Reply("SUCCESS","Mock gateway confirmed the retry.");case "NO_RESPONSE","LATE_SUCCESS"->new Reply("UNKNOWN","Gateway response is unknown; funds remain in HOLD.");default->new Reply("PENDING","Gateway accepted the request; confirmation is pending.");};}
 Reply enquire(PaymentWorkflowService.Row p,Instant now){long elapsed=Duration.between(p.createdAt(),now).getSeconds();return switch(p.scenario()){case "DELAYED_SUCCESS"->elapsed>=delayed?new Reply("SUCCESS","Mock gateway confirmed delayed success."):new Reply("PENDING","Still processing.");case "DECLINE_ONCE"->p.attempts()<=1?new Reply("DECLINED_RETRYABLE","Explicit decline permits one retry."):new Reply("SUCCESS","Retry confirmed.");case "NO_RESPONSE"->new Reply("UNKNOWN","No confirmed gateway result.");case "LATE_SUCCESS"->elapsed>=late?new Reply("SUCCESS","Late gateway success confirmed; held funds can settle."):new Reply("UNKNOWN","No confirmed gateway result.");case "IMMEDIATE_FAILURE"->new Reply("FAILED","Gateway explicitly confirmed failure.");default->new Reply("SUCCESS","Gateway confirmed success.");};}
 record Reply(String status,String note){}
}
