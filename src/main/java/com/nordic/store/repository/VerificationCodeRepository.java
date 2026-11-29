package com.nordic.store.repository;

import com.nordic.store.model.VerificationCode;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, Long> {
    Optional<VerificationCode> findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByIdDesc(String email, String purpose);
}
