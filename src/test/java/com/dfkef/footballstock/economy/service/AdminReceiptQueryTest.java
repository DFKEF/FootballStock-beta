package com.dfkef.footballstock.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.AdminReceiptResponse;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class AdminReceiptQueryTest {
    @Test
    void mapsAllRepositoryLinesForSelectedReceiptPage() {
        AccountTransactionRepository repository = mock(AccountTransactionRepository.class);
        AccountTransactionService service = new AccountTransactionService(repository, Clock.systemUTC());
        PageRequest request = PageRequest.of(0, 1);
        when(repository.findReceiptGroupIds(1L, null, TransactionReason.TRADE, null, null, null, request))
                .thenReturn(new PageImpl<>(List.of("group"), request, 7));
        AccountTransaction trade = AccountTransaction.builder().groupId("group").accountType(AccountType.USER)
                .reason(TransactionReason.TRADE).cashDelta(-1_000L).createdAt(Instant.EPOCH).build();
        AccountTransaction fee = AccountTransaction.builder().groupId("group").accountType(AccountType.FEE_SINK)
                .reason(TransactionReason.FEE).cashDelta(1_000L).createdAt(Instant.EPOCH).build();
        when(repository.findReceiptLines(List.of("group"))).thenReturn(List.of(trade, fee));

        AdminReceiptResponse.Receipts response = service.getReceipts(
                1L, null, TransactionReason.TRADE, null, null, null, 0, 1);

        assertEquals(7L, response.totalElements());
        assertEquals(0, response.page());
        assertEquals(1, response.size());
        assertEquals(7, response.totalPages());
        assertEquals(2, response.content().getFirst().lines().size());
        assertEquals("FEE", response.content().getFirst().lines().get(1).reason());
        assertEquals("FEE_SINK", response.content().getFirst().lines().get(1).accountType());
        assertEquals(0L, response.content().getFirst().cashDeltaUnit());
        verify(repository).findReceiptGroupIds(
                1L, null, TransactionReason.TRADE, null, null, null, request);
        verify(repository).findReceiptLines(List.of("group"));
    }
}
