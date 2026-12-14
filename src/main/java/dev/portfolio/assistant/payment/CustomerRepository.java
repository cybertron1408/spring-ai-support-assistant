package dev.portfolio.assistant.payment;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerRepository extends JpaRepository<Customer, String> {

    List<Customer> findAllByOrderByIdAsc();
}
