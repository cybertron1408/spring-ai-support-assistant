package dev.portfolio.assistant.demo;

import static dev.portfolio.assistant.payment.PaymentMethod.CARD;
import static dev.portfolio.assistant.payment.PaymentMethod.NETBANKING;
import static dev.portfolio.assistant.payment.PaymentMethod.UPI;
import static dev.portfolio.assistant.payment.PaymentStatus.CAPTURED;
import static dev.portfolio.assistant.payment.PaymentStatus.FAILED;
import static dev.portfolio.assistant.payment.PaymentStatus.PENDING;

import dev.portfolio.assistant.payment.Customer;
import dev.portfolio.assistant.payment.CustomerRepository;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.PaymentMethod;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.payment.PaymentStatus;
import dev.portfolio.assistant.refund.RefundRequestRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.session.SessionAttributes;
import org.springframework.ai.session.SessionService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Three fictional customers with payments in every state the assistant has to handle. Dates are relative to now,
 * so the refund window always behaves the same way in the demo. All names and emails are made up.
 */
@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoData.class);

    private final CustomerRepository customers;

    private final PaymentRepository payments;

    private final RefundRequestRepository refundRequests;

    private final SessionService sessions;

    private final Clock clock;

    private final EntityManager entityManager;

    public DemoData(CustomerRepository customers, PaymentRepository payments, RefundRequestRepository refundRequests,
            SessionService sessions, Clock clock, EntityManager entityManager) {
        this.entityManager = entityManager;
        this.customers = customers;
        this.payments = payments;
        this.refundRequests = refundRequests;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (customers.count() == 0) {
            reset();
        }
    }

    /** Deletes the demo customers' conversations, refund requests and payments, and loads them again. */
    @Transactional
    public void reset() {
        for (Customer customer : customers.findAll()) {
            sessions.findByMetadata(SessionAttributes.PRINCIPAL_NAME, customer.getId())
                .forEach(session -> sessions.delete(session.id()));
        }
        refundRequests.deleteAllInBatch();
        payments.deleteAllInBatch();
        customers.deleteAllInBatch();
        // The bulk deletes bypass the persistence context: forget the customers loaded above, or saving the new
        // ones would merge into those stale copies instead of inserting them.
        entityManager.clear();

        customers.saveAll(List.of(new Customer("CUS-1001", "Asha Verma", "asha.verma@example.com"),
                new Customer("CUS-1002", "Rahul Menon", "rahul.menon@example.com"),
                new Customer("CUS-1003", "Meera Iyer", "meera.iyer@example.com")));
        Instant now = clock.instant();
        payments.saveAll(List.of(
                payment("PAY-24001", "CUS-1001", "ORD-5001", "Wireless headphones", 2_499_00, CARD, CAPTURED, null,
                        now.minus(Duration.ofDays(3))),
                payment("PAY-24002", "CUS-1001", "ORD-5002", "Yoga mat", 899_00, UPI, FAILED,
                        "Insufficient funds in the bank account", now.minus(Duration.ofDays(1))),
                payment("PAY-24003", "CUS-1001", "ORD-5003", "Desk lamp", 1_250_00, UPI, FAILED,
                        "Bank timed out after debiting the account; automatic reversal started",
                        now.minus(Duration.ofDays(2))),
                payment("PAY-24004", "CUS-1001", "ORD-5004", "Running shoes", 4_999_00, CARD, CAPTURED, null,
                        now.minus(Duration.ofDays(45))),
                payment("PAY-24005", "CUS-1001", "ORD-5005", "Coffee beans, 1 kg", 650_00, UPI, CAPTURED, null,
                        now.minus(Duration.ofDays(10))).withRefunded(650_00),
                payment("PAY-24011", "CUS-1002", "ORD-5011", "Bluetooth speaker", 1_999_00, UPI, CAPTURED, null,
                        now.minus(Duration.ofDays(2)).minus(Duration.ofMinutes(1))),
                payment("PAY-24012", "CUS-1002", "ORD-5011", "Bluetooth speaker", 1_999_00, UPI, CAPTURED, null,
                        now.minus(Duration.ofDays(2))),
                payment("PAY-24013", "CUS-1002", "ORD-5012", "Office chair", 15_000_00, NETBANKING, PENDING, null,
                        now.minus(Duration.ofMinutes(20))),
                payment("PAY-24021", "CUS-1003", "ORD-5021", "Cookware set", 3_200_00, CARD, CAPTURED, null,
                        now.minus(Duration.ofDays(8))).withRefunded(1_200_00),
                payment("PAY-24022", "CUS-1003", "ORD-5022", "Steel water bottle", 499_00, UPI, CAPTURED, null,
                        now.minus(Duration.ofHours(5)))));
        log.info("Demo data loaded: {} customers, {} payments", customers.count(), payments.count());
    }

    private static Payment payment(String id, String customerId, String orderId, String description, long amountMinor,
            PaymentMethod method, PaymentStatus status, String failureReason, Instant createdAt) {
        return new Payment(id, customerId, orderId, description, amountMinor, "INR", method, status, failureReason,
                createdAt);
    }
}
