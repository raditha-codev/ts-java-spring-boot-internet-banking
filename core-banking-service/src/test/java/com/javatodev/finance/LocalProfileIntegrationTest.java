package com.javatodev.finance;

import com.javatodev.finance.model.dto.request.FundTransferRequest;
import com.javatodev.finance.model.dto.response.FundTransferResponse;
import com.javatodev.finance.repository.BankAccountRepository;
import com.javatodev.finance.repository.TransactionRepository;
import com.javatodev.finance.repository.UserRepository;
import com.javatodev.finance.repository.UtilityAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class LocalProfileIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Autowired
    private UtilityAccountRepository utilityAccountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void localProfileRunsFlywayMigrationsAndServesSeededData() {
        assertThat(userRepository.count()).isEqualTo(4);
        assertThat(bankAccountRepository.count()).isEqualTo(14);
        assertThat(utilityAccountRepository.count()).isEqualTo(6);

        ResponseEntity<String> userResponse = restTemplate.getForEntity("/api/v1/user", String.class);
        assertThat(userResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(userResponse.getBody()).contains("100015003000");

        ResponseEntity<String> utilityResponse = restTemplate.getForEntity("/api/v1/account/util-account/vodafone", String.class);
        assertThat(utilityResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(utilityResponse.getBody()).contains("VODAFONE");

        long beforeCount = transactionRepository.count();
        FundTransferRequest transferRequest = new FundTransferRequest(
            "100015003000", "100015003001", new BigDecimal("25.00")
        );
        ResponseEntity<FundTransferResponse> transferResponse = restTemplate.postForEntity(
            "/api/v1/transaction/fund-transfer", transferRequest, FundTransferResponse.class
        );
        assertThat(transferResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(transferResponse.getBody()).isNotNull();
        assertThat(transferResponse.getBody().getTransactionId()).isNotBlank();
        assertThat(transactionRepository.count()).isEqualTo(beforeCount + 2);
    }
}
