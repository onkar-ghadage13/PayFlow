package com.playflow.payment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component class PayRescueSweeper {private final PaymentWorkflowService payments;PayRescueSweeper(PaymentWorkflowService payments){this.payments=payments;}@Scheduled(fixedDelayString="${app.payrescue.sweep-interval-ms:60000}")void sweep(){payments.sweep();}}
