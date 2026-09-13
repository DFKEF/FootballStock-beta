package com.dfkef.footballstock.economy.dto;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;

public record EntryLine(TransactionReason reason, AccountType accountType, Member member, Player player,
                        long cashDelta, long shareDelta) {
}
