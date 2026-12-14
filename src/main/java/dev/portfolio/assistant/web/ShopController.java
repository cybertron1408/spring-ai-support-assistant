package dev.portfolio.assistant.web;

import dev.portfolio.assistant.assistant.AssistantExceptions.CustomerNotFoundException;
import dev.portfolio.assistant.config.ModelInfo;
import dev.portfolio.assistant.demo.DemoData;
import dev.portfolio.assistant.helpcentre.HelpCentre;
import dev.portfolio.assistant.helpcentre.HelpMatch;
import dev.portfolio.assistant.payment.CustomerRepository;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.refund.RefundPolicy;
import dev.portfolio.assistant.refund.RefundService;
import dev.portfolio.assistant.refund.RefundStatus;
import dev.portfolio.assistant.web.Dtos.CustomerView;
import dev.portfolio.assistant.web.Dtos.DecisionRequest;
import dev.portfolio.assistant.web.Dtos.InfoView;
import dev.portfolio.assistant.web.Dtos.PaymentView;
import dev.portfolio.assistant.web.Dtos.RefundRequestView;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The staff side of the demo: customers, payments, and the refund requests the assistant filed. Unauthenticated
 * here for the demo; in a real system these sit behind staff sign-in.
 */
@RestController
public class ShopController {

    private final CustomerRepository customers;

    private final PaymentRepository payments;

    private final RefundService refunds;

    private final RefundPolicy policy;

    private final HelpCentre helpCentre;

    private final ModelInfo modelInfo;

    private final ObjectProvider<DemoData> demoData;

    public ShopController(CustomerRepository customers, PaymentRepository payments, RefundService refunds,
            RefundPolicy policy, HelpCentre helpCentre, ModelInfo modelInfo, ObjectProvider<DemoData> demoData) {
        this.customers = customers;
        this.payments = payments;
        this.refunds = refunds;
        this.policy = policy;
        this.helpCentre = helpCentre;
        this.modelInfo = modelInfo;
        this.demoData = demoData;
    }

    @Operation(summary = "The demo customers")
    @GetMapping("/api/customers")
    public List<CustomerView> customers() {
        return customers.findAllByOrderByIdAsc().stream().map(CustomerView::of).toList();
    }

    @Operation(summary = "A customer's payments, newest first")
    @GetMapping("/api/customers/{customerId}/payments")
    @Transactional(readOnly = true)
    public List<PaymentView> payments(@PathVariable String customerId) {
        if (!customers.existsById(customerId)) {
            throw new CustomerNotFoundException(customerId);
        }
        return payments.findByCustomerIdOrderByCreatedAtDesc(customerId).stream().map(PaymentView::of).toList();
    }

    @Operation(summary = "Refund requests, newest first; filter with status=PENDING_APPROVAL, APPROVED or REJECTED")
    @GetMapping("/api/refund-requests")
    public List<RefundRequestView> refundRequests(@RequestParam(required = false) RefundStatus status) {
        return refunds.list(status).stream().map(RefundRequestView::of).toList();
    }

    @Operation(summary = "Approve a refund request (records the refund on the payment)")
    @PostMapping("/api/refund-requests/{reference}/approve")
    public RefundRequestView approve(@PathVariable String reference, @Valid @RequestBody DecisionRequest decision) {
        return RefundRequestView.of(refunds.approve(reference, decision.staff().strip(), decision.note()));
    }

    @Operation(summary = "Reject a refund request")
    @PostMapping("/api/refund-requests/{reference}/reject")
    public RefundRequestView reject(@PathVariable String reference, @Valid @RequestBody DecisionRequest decision) {
        return RefundRequestView.of(refunds.reject(reference, decision.staff().strip(), decision.note()));
    }

    @Operation(summary = "Put the demo data back: payments, refund requests and conversations")
    @PostMapping("/api/demo/reset")
    public ResponseEntity<Void> reset() {
        DemoData data = demoData.getIfAvailable();
        if (data == null) {
            return ResponseEntity.notFound().build();
        }
        data.reset();
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "What the retriever finds in the help centre for a question, with similarity scores")
    @GetMapping("/api/help-centre/search")
    public List<HelpMatch> searchHelpCentre(@RequestParam String q) {
        return helpCentre.search(q);
    }

    @Operation(summary = "Which models are configured, and whether the help centre is indexed")
    @GetMapping("/api/info")
    public InfoView info() {
        return new InfoView(modelInfo.chatProvider(), modelInfo.chatModel(), modelInfo.embeddingModel(),
                helpCentre.isIndexed(), helpCentre.articleCount(), helpCentre.sections().size(), policy.windowDays());
    }
}
