package dev.portfolio.assistant.payment;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, String> {

    List<Payment> findTop10ByCustomerIdOrderByCreatedAtDesc(String customerId);

    List<Payment> findByCustomerIdOrderByCreatedAtDesc(String customerId);

    Optional<Payment> findByIdIgnoreCaseAndCustomerId(String id, String customerId);

    List<Payment> findByOrderIdIgnoreCaseAndCustomerIdOrderByCreatedAtAsc(String orderId, String customerId);

    List<Payment> findByOrderIdIgnoreCaseOrderByCreatedAtAsc(String orderId);

    /** Takes a row lock (SELECT ... FOR UPDATE) for the rest of the transaction. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> lockById(@Param("id") String id);
}
