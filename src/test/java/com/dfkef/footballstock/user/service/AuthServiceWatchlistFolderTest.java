package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.market.domain.WatchlistFolder;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceWatchlistFolderTest {

    @Test
    void testSignUpCreatesDefaultWatchlistFolder() {
        MemberRepository memberRepository = mock(MemberRepository.class);
        WatchlistFolderRepository watchlistFolderRepository = mock(WatchlistFolderRepository.class);
        AuthService service = new AuthService(
                memberRepository,
                watchlistFolderRepository,
                mock(WalletRepository.class),
                mock(PasswordEncoder.class),
                mock(JwtTokenProvider.class),
                mock(AccountTransactionService.class),
                Clock.fixed(Instant.parse("2026-08-22T00:00:00Z"), ZoneOffset.UTC)
        );

        service.testSignUp(new SignupRequest("gunho@example.com", "password", "gunho"));

        ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
        verify(memberRepository).save(memberCaptor.capture());
        ArgumentCaptor<WatchlistFolder> folderCaptor = ArgumentCaptor.forClass(WatchlistFolder.class);
        verify(watchlistFolderRepository).save(folderCaptor.capture());
        WatchlistFolder folder = folderCaptor.getValue();
        assertSame(memberCaptor.getValue(), folder.getMember());
        assertEquals("기본", folder.getName());
        assertEquals(0, folder.getSortOrder());
    }
}
