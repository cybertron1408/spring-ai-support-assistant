package dev.portfolio.assistant.refund;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {

    Optional<RefundRequest> findByReference(String reference);

    Optional<RefundRequest> findFirstByPaymentIdAndStatus(String paymentId, RefundStatus status);

    List<RefundRequest> findByStatusOrderByCreatedAtAsc(RefundStatus status);

    List<RefundRequest> findAllByOrderByCreatedAtDesc();

    List<RefundRequest> findByCustomerIdOrderByCreatedAtDesc(String customerId);
}
