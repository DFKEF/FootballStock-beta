# 흐름 정의
#   [제목, 설명, [행, 행, ...]]
#   행  = [박스, 박스, ...]        나란히 놓인다
#   박스 = {"k": 색, "t": 무슨 일, "s": 한 줄 설명, "g": [그룹, ...]}
#   그룹 = [클래스명, [메서드, 메서드, ...]]      클래스마다 흰 카드 하나
#   그룹 뒤에 "alt"를 적으면 메서드 사이가 "또는"(갈라지는 경로), "ind"면 "·"(독립 작업)로 그려진다. 없으면 ↓(부르는 순서)
#   k : ext(외부) calc(계산) out(저장) nu(진입) live(주기 실행) fail(장애 갈래 — 점선 영역에 들어간다)
#       doc(설계 문서와 현재 코드가 다른 곳 — 양쪽을 같이 적는다)
#   fail 박스에 "c":1 이 있으면 옆의 정상 박스가 아니라 바로 위 장애 영역에서 이어진다는 뜻

FLOWS = [

["경기 하나가 배당까지 — 전체 흐름", "경기가 등록돼서 배당이 지급될 때까지의 큰 순서. 상자의 → 링크로 상세 흐름에 들어간다. FT 때 저장하는 것과 유예 뒤 다시 받는 것은 다른 단계다.", [
 [{"k":"live","t":"자동 — 매일 00:00에 향후 7일 경기를 등록한다","s":"상장 선수의 현재 팀을 확정하고 그 팀 일정에서 경기를 만든다",
   "g":[["APIbasedSyncService",["syncUpcomingAtMidnight","upsertFixture"]]],
   "j":"매일 경기 등록"},
  {"k":"nu","t":"관리자 — 경기 번호로 직접 지정한다","s":"자동이 못 잡았거나 소속 지연으로 빠진 경기 · 경기 번호로 넣으면 지난 킥오프도 받는다(대진을 손으로 적는 수기 등록만 미래 킥오프)",
   "g":[["AdminFixtureController",["registerApiFootballFixture"]],["APIbasedSyncService",["registerFixture"]]],
   "j":"관리자가 경기·명단을 확정한다"}],

 [{"k":"out","t":"자동 — 선수의 현재 팀으로 명단을 만든다","s":"선수 팀 번호가 그 경기 홈·원정 팀과 맞아야 행이 생긴다",
   "g":[["FixtureRosterService",["replaceRoster"]],["APIbasedSyncService",["rosterEntryFor"]]]},
  {"k":"nu","t":"관리자 — 제외·홈·원정을 직접 확정한다","s":"선수 번호 · 팀 번호 · 홈/원정을 그대로 박는다",
   "g":[["AdminManualFeedController",["registerFixtureRoster"]],["FixtureRosterService",["register"]]],
   "j":"관리자가 경기·명단을 확정한다"}],

 [{"k":"live","t":"킥오프 30분 전 — 소속 재확인 + odds 확보","s":"주기 작업이 아니라 경기마다 잡는 단발 예약 · 실패하면 5분 뒤 다시",
   "g":[["FixtureRecheckScheduler",["runPreflight"]],["APIbasedSyncService",["recheckFixture"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"}],

 [{"k":"live","t":"설정 주기마다 경기를 조회한다","s":"LIVE 전체 + 킥오프 폴링 주기(최소 1분) 전까지 온 SCHEDULED · 상태·이벤트·스탯이 한 응답에",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]],
   "j":"라이브 폴링"}],

 [{"k":"calc","a":"branch","q":"API가 준 경기 상태는?","e":"NS · 시작 전","t":"아직 시작 전","s":"대진·킥오프만 갱신하고 다음 틱",
   "g":[["Fixture",["updateFromApi"]]]},
  {"k":"calc","e":"1H·HT·2H · 진행 중","t":"진행 중","s":"이벤트 저장 · 봇 평점 갱신 → 다음 틱",
   "g":[["LiveEventPollingScheduler",["pollStats"]],["ApiFootballEventProvider",["ingestSnapshot"]]]},
  {"k":"calc","e":"FT·AET·PEN · 종료","t":"종료 확인","s":"아래로 이어진다",
   "g":[["LiveEventPollingScheduler",["pollFixture"]]]}],

 [{"k":"calc","t":"FT — odds부터 확인한다","s":"w가 없으면 체인을 한 번 돌린다 · 전원 없음이어도 종료 처리하고 알린다 — 보류는 정산 직전 확인에서",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]]],
   "j":"odds 스냅샷 → 난이도 w"}],

 [{"k":"out","t":"FT 시점 스탯·이벤트를 저장한다","s":"명단에 있고 응답에 없는 선수는 결장 0점 행",
   "g":[["StatIngestService",["ingest"]],["ApiFootballEventProvider",["ingestSnapshot"]]]}],

 [{"k":"out","t":"FINISHED로 바꾸고 보유량을 얼린다","s":"finishedAt 기록 · 명단 전원의 FT 시점 보유 수량",
   "g":[["EventIngestService",["onFullTime"]],["Fixture",["finish"]],["DividendService",["onFullTime"]]]}],

 [{"k":"live","t":"유예 하루를 기다린다","s":"settlement_grace_minutes = 1440 · 득점자 정정이 끝날 시간",
   "g":[["FixtureSettlementService",["findDueFixtureIds"]]],
   "j":"정산 보류·해제"}],

 [{"k":"ext","t":"마지막 확인 — 스탯·이벤트를 다시 받는다","s":"API 경기만 · FT 때 저장한 행을 최종본으로 덮는다",
   "g":[["FixtureSettlementService",["finalCheck"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"out","t":"배당을 계산해 지급하고 닫는다","s":"S × w × D · FT 시점 보유자에게 · SETTLED",
   "g":[["DividendService",["settle"]],["Fixture",["markSettled"]]]}],
]],

["선수 상장", "관리자가 선수 한 명을 종목으로 만든다. 프로필 확인과 미리보기는 저장하지 않고, 실제 상장은 전부 한 트랜잭션이다.", [
 [{"k":"nu","t":"관리자가 선수 정보를 확인하고 미리 본다","s":"선수 번호와 몸값을 넣는다 · 자동으로 소속을 못 정하면 후보를 보고 팀을 골라 다시 요청한다 · 미리보기는 검사 결과와 동결 예정값만 보여 준다",
   "g":[["AdminPlayerController",["getPlayerInfo","getCurrentClubCandidates","previewListing"]],
        ["ListingService",["getListingRequest","previewListing"]]]},
  {"k":"nu","t":"관리자가 상장을 요청한다","s":"선수 번호·몸값과, 고른 팀이 있으면 그 팀 번호",
   "g":[["AdminPlayerController",["listPlayer"]],["ListingService",["listPlayer"]]]},
  {"k":"nu","t":"수기 상장 — 값을 직접 넣는다","s":"API가 막혔을 때 · 시즌 스탯·팀·일정·달력을 요청 본문에 담는다 · 외부 소속 확인은 하지 않는다",
   "g":[["AdminPlayerController",["listPlayerByManual"]],["ManualListingService",["listPlayer"]]]}],

 [{"k":"ext","t":"현재 소속을 다시 확인한다","s":"매일 경기 등록과 같은 판정(지원 정규리그 · 현재 명단 · 같은 구단 Opta · 이적 기록) · 관리자가 고른 팀은 이번 후보 안에 있을 때만 받아 준다",
   "g":[["ApiFootballListingDataProvider",["fetchPlayerListingInfo","inspectCurrentClub","selectCurrentTeam"]]],
   "j":"매일 경기 등록"},
  {"k":"fail","t":"소속을 못 정하면 상장하지 않는다","s":"자동 미확정이고 고른 팀도 없거나, 고른 팀이 후보에 없다 · 선수·주식·봇을 하나도 만들지 않는다",
   "r":"관리자가 후보 목록을 보고 팀을 골라 다시 요청한다. 조회 자체가 실패했으면 고른 팀으로 우회하지 않는다",
   "g":[["ApiFootballListingDataProvider",["selectCurrentTeam","fetchCurrentClubCandidates"]]]}],

 [{"k":"ext","t":"API-Football에서 받는다","s":"최근 두 시즌과 그 주변 사실",
   "g":[["PlayerSeasonStatsProvider",["fetchSeasons","fetchSeasonStats"]],
        ["ListingDataProvider",["fetchTeam","fetchTransfers","fetchTeamSeasonFixtures"]]]},
  {"k":"calc","t":"수기 — 넣은 값을 같은 계약으로 준다","s":"Map으로 담아 Provider인 척한다 · 아래 계산 경로는 하나뿐",
   "g":[["ManualPlayerDataProvider",
         ["setData","fetchSeasons","fetchSeasonStats","fetchTeam","fetchTeamSeasonFixtures"]]]}],

 [{"k":"calc","t":"계산에 넣을 대회 조각을 고른다","s":"국가대표 → 분류 없는 대회·제외 대회 → 남은 조각의 평점 결측 순서 · 분자(점수)와 분모(팀 경기 수)가 같은 목록을 쓴다",
   "g":[["ListingService",["includedStats","isIncludedCompetition","loadCompetitionTypes"]]]},
  {"k":"nu","t":"분류 없는 대회는 빼고 경고로 남긴다","s":"시즌·대회 번호와 함께 모은다 · 상장을 막지 않는다 · 제외 대회(EXCLUDED_FROM_ES0)에는 경고를 붙이지 않는다",
   "g":[["ListingService",["isIncludedCompetition","sortedWarnings"]]]}],

 [{"k":"calc","t":"과거 성적을 환산한다","s":"조각마다 리그 계수를 곱한다",
   "g":[["StatScoreCalculator",["seasonAggregateMilli"]],
        ["HistoricalScoreNormalizer",["coefficientFor","adjustedTotalMilli"]]]},
  {"k":"ext","t":"Opta 리그 강도를 읽는다","s":"묶음 먼저 · 리그 나중",
   "g":[["LeagueStrengthSnapshotRepository",
         ["findLatestSourceAsOfDate","findBySourceAndSourceAsOfDateAndLeagueId"]]]}],

 [{"k":"calc","t":"기대 기준선을 뽑는다","s":"두 시즌 70대 30 · 하한 0.5",
   "g":[["Es0Calculator",["calculateMilli"]]]}],

 [{"k":"calc","t":"가격과 배당을 확정한다","s":"여기서 영구 동결",
   "g":[["ListingService",["listPlayer"]]]}],

 [{"k":"out","t":"주식을 발행한다","s":"1만 주를 국고로",
   "g":[["AccountTransactionService",["record"]]]},
  {"k":"out","t":"종목을 저장한다","s":"이 행이 체결의 락 대상",
   "g":[["PlayerRepository",["save"]]]},
  {"k":"out","t":"봇 41개를 만들고 초기 자산을 배정한다","s":"시장조성봇은 30% 기준량의 절반 · 방향성 봇 40개는 예산의 최대 절반을 주식으로 받는다 · 출전 기준값 p₀와 시장조성봇 가격표도 여기서 정한다",
   "g":[["BotSetupService",["setupBots"]]],
   "j":"상장 직후 봇 배치"}],

 [{"k":"out","t":"산정 근거를 남긴다","s":"시즌마다 한 행 · 출전 수도 함께 · 재검산용",
   "g":[["Es0SeasonInputSnapshotRepository",["saveAll"]]]}],

 [{"k":"out","t":"선수 번호와 제외한 대회 경고를 돌려준다","s":"관리자 화면이 어떤 대회가 계산에서 빠졌는지 보여 줄 수 있다",
   "g":[["ListingService",["listPlayer","sortedWarnings"]]]}],
]],

["주문 접수 → 체결", "유저와 봇이 같은 알맹이(OrderExecutor)를 탄다. 들어오는 문은 다섯이고, 문마다 다른 것은 시장조성봇 호가를 누가 앞뒤로 맞추느냐(정합화)뿐이다. 유저 주문과 옛 봇 주문은 알림(PUBLISH)을 켜서 정합화를 이벤트로 부르고, 봇 서비스가 내는 주문은 알림을 끄고(SUPPRESS) 자기가 직접 부른다. 접수와 매칭이 한 트랜잭션이다 (D21).", [
 [{"k":"nu","t":"유저가 주문한다","s":"HTTP · 알림 켬",
   "g":[["OrderController",["placeOrder"]],["OrderService",["placeOrder"]]]},
  {"k":"live","t":"옛 시장조성봇이 주문한다","s":"가격표 상태가 없는 종목만 · post-only 문 · 알림 켬",
   "g":[["BotEngine",["tick"]],["OrderService",["placePostOnlyOrder"]]],
   "j":"봇 틱"},
  {"k":"live","t":"모멘텀·공포형 의도를 접수한다","s":"커밋해 둔 PENDING 의도 하나씩 · 알림 끔 · 앞뒤 정합화와 접수 가능 검사를 이 서비스가 직접 한다",
   "g":[["BotOrderService",["submitBotSignal"]],["OrderService",["checkOrderSubmission","placeOrder"]]],
   "j":"봇 틱"},
  {"k":"live","t":"시장조성봇 정합화가 호가를 낸다","s":"정합화 안에서 부르므로 알림 끔 · 알리면 정합화가 자기 자신을 다시 부른다",
   "g":[["MarketMakerOrderManager",["submitLevels"]],["OrderService",["placeOrder"]]],
   "j":"시장조성봇 — 가격표 정합화"},
  {"k":"live","t":"실적봇 회차가 주문한다","s":"알림 끔 · 앞뒤 정합화는 회차 서비스가 직접 한다",
   "g":[["ValueTradingCycleService",["submit"]],["OrderService",["placeOrder"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"calc","t":"종목 행을 잠그고 거래 중인 종목인지 본다","s":"이 종목의 주문을 줄 세운다 · LISTED가 아니면 새 주문 거절",
   "g":[["OrderService",["placeOrder"]],["PlayerRepository",["findWithLockById"]]]}],

 [{"k":"calc","t":"명령 전 — 시장조성봇 호가를 먼저 맞춘다","s":"알림을 켠 문은 OrderSubmissionStarted 이벤트로, 봇 서비스 문은 직접 부른다 · 같은 스레드·같은 트랜잭션 · 상장 직후·재시작·직전 변화로 비어 있는 호가를 채운다 · 가격표 상태가 없는 종목은 아무 일도 없다",
   "g":[["BotOrderService",["onOrderSubmissionStarted","manageMarketMakerOrders"]],["MarketMakerStrategy",["manageOrders"]],
        ["MarketMakerOrderManager",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"calc","t":"주문이 유효한지 본다","s":"봇이면 종목 OFF 여부 · 값 밴드 ±30% · 자전 거래 차단",
   "g":[["OrderExecutor",["submit"]],["OrderValidator",["validatePriceBand","validateSelfCross"]]]},
  {"k":"fail","t":"유효하지 않으면 거절한다","s":"아무것도 잠그지 않고 트랜잭션째 되돌린다",
   "r":"옛 봇 주문은 거절 로그를 남기고 남은 의도를 계속 낸다. 모멘텀·공포형은 접수 전 검사에서 정상 거절을 먼저 걸러 낸다. 실적봇 회차는 거절 코드를 보류 이유로 남긴다",
   "g":[["OrderExecutor",["submit"]]]},
  {"k":"fail","t":"post-only 문이면 바로 체결될 상대가 있을 때 접수하지 않는다","s":"옛 시장조성봇 경로만 · 예약·저장 전에 멈춘다",
   "r":"접수하지 않은 것이라 거절 로그도 없다. 다음 틱에 다시 계산한다",
   "g":[["OrderExecutor",["submit"]],["OrderRepository",["findBestCounterOrderForUpdate"]]]}],

 [{"k":"out","t":"살 돈이나 팔 주식을 잠근다","s":"접수 시점 수수료율을 주문에 고정(모멘텀·공포형은 검사 때 받은 수수료율) · 매수는 주문 금액 + 올림 수수료 · 아직 소유권은 안 넘어간다",
   "g":[["OrderExecutor",["submit"]],["Wallet",["reserve"]],["Holding",["reserve"]]]}],

 [{"k":"out","t":"주문을 저장하고 매칭 전에 연결을 남긴다","s":"실적봇은 회차 연결 행 · 모멘텀·공포형은 근거에 주문 번호 · 즉시 체결돼도 정산이 회차를 찾을 수 있게 · 연결이 실패하면 주문·예약까지 같이 되돌린다",
   "g":[["OrderExecutor",["submit"]],["ValueTradingCycleOrderRepository",["save"]],["BotOrderSignal",["link"]]]}],

 [{"k":"calc","a":"branch","q":"값이 맞는 반대편 주문이 있나?","e":"없다","t":"미체결로 남는다",
   "s":"잠긴 돈·주식은 잠긴 채 대기 · 최근 체결가는 그대로다. 주문만으로는 값이 안 바뀐다",
   "g":[["MatchingEngine",["match"]]]},
  {"k":"calc","e":"일부만 맞는다","t":"맞는 만큼 체결하고 잔량은 대기","s":"잔량에 해당하는 예약은 계속 잠겨 있다",
   "g":[["MatchingEngine",["match"]]]},
  {"k":"calc","e":"전부 맞는다","t":"전량 체결","s":"값·접수 시각·번호 순서로 상대를 고른다",
   "g":[["MatchingEngine",["match"]]]}],

 [{"k":"out","t":"체결을 확정한다","s":"수수료를 떼고 현금·주식 소유권을 옮긴다 · 이때 최근 체결가가 바뀐다",
   "g":[["TradeSettler",["settle"]],["Wallet",["deposit"]],["Holding",["addBought"]]]},
  {"k":"out","t":"거래 기록에 남긴다","s":"현금 합 0 · 주식 합 0",
   "g":[["AccountTransactionService",["record"]]]}],

 [{"k":"out","t":"시장조성봇이 한쪽이면 순판매량 N을 옮긴다","s":"시장조성봇 매도 +수량 · 매수 −수량 · 체결과 같은 트랜잭션",
   "g":[["TradeSettler",["settle"]],["MarketMakerState",["recordMarketSale","recordMarketPurchase"]]]},
  {"k":"out","t":"실적봇 회차 주문이면 회차 사용량을 더한다","s":"매수는 대금 + 매수 수수료 · 매도는 수량 · 연결된 회차가 없으면 체결 전체를 되돌린다",
   "g":[["TradeSettler",["settle","findValueCycle"]],["ValueTradingCycle",["recordBuyFill","recordSellFill"]]]}],

 [{"k":"calc","t":"명령 후 — 바뀐 N·자산을 시장조성봇 호가에 반영한다","s":"알림을 켠 문은 OrderBookChanged 이벤트로, 봇 서비스 문은 직접 부른다 · 같은 선수 락 안",
   "g":[["BotOrderService",["onOrderBookChanged","manageMarketMakerOrders"]],["MarketMakerStrategy",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"out","t":"커밋된 체결만 차트·실시간으로 간다","s":"롤백된 체결은 화면 봉에 안 남는다",
   "g":[["AfterCommitTradeEventListener",["handle"]],["LiveCandlePublisher",["publishChangedCandles"]]],
   "j":"주가 — 체결 → 봉 → 차트·실시간"},
  {"k":"calc","t":"바뀐 값과 자산이 다음 봇 판단의 입력이 된다","s":"5초 뒤 회차가 이 값을 읽는다",
   "g":[["BotContextFactory",["loadTickSnapshot"]]],
   "j":"봇 틱"}],

 [{"k":"calc","a":"none","t":"취소는 남은 수량의 예약만 푼다","s":"이미 체결된 부분은 되돌리지 않는다 · 정정은 취소 + 새 주문이라 우선순위가 새로 매겨진다",
   "g":[["OrderService",["cancelOrder","modifyOrder"]],["OrderExecutor",["cancel"]],
        ["Wallet",["releaseReserved"]],["Holding",["releaseReserved"]]],
   "j":"주문 정정·취소"}],
]],

["매일 경기 등록", "UTC 00:00. 상장 선수의 현재 팀을 확정하고 향후 7일 경기를 넣는다. 실패한 선수는 30분마다 다시 · 한 번에 하나만 돈다.", [
 [{"k":"live","t":"매일 자정에 깨어난다","s":"한도 정지 플래그를 풀고 시작",
   "g":[["APIbasedSyncService",["syncUpcomingAtMidnight","syncUpcoming"]]]},
  {"k":"live","t":"서버를 켤 때 한 번","s":"자정을 꺼진 채 넘긴 날 대비",
   "g":[["APIbasedSyncService",["syncUpcomingOnApplicationReady"]]]},
  {"k":"live","t":"30분마다 실패분만","s":"pending에 남은 선수만 · 비어 있으면 안 돎",
   "g":[["APIbasedSyncService",["retryPendingPlayers"]]]}],

 [{"k":"calc","t":"한 번에 하나만 돈다","s":"이미 도는 중이면 이번 회차는 건너뜀 · 실패 선수는 pending에",
   "g":[["APIbasedSyncService",["synchronizeTask"]]]}],

 [{"k":"calc","t":"이번 회차의 지원 정규리그 목록을 고정한다","s":"최신 Opta 묶음에 있으면서 분류가 DOMESTIC_LEAGUE인 리그와 그 순위 · 회차 안의 모든 선수가 같은 목록을 쓴다",
   "g":[["ApiFootballListingDataProvider",["loadCurrentClubSnapshot"]]]},
  {"k":"fail","t":"목록을 못 만들면 아무도 판정하지 않는다","s":"Opta 묶음이 없거나 지원 정규리그가 0개 · 선수 전원을 pending에 넣는다",
   "r":"소속·경기·명단은 그대로 둔다. Opta CSV나 리그 분류가 채워진 뒤의 재시도에서 이어진다",
   "g":[["APIbasedSyncService",["synchronize"]]]}],

 [{"k":"ext","t":"선수마다 소속 후보와 각 팀의 현재 참가 대회를 받는다","s":"/players/squads 후보에서 국가대표를 빼고 남은 팀마다 /leagues?current=true · 같은 팀은 회차 안에서 한 번만 묻는다",
   "g":[["ApiFootballListingDataProvider",["fetchCurrentClub","inspectCurrentClub","fetchClubTeams","fetchCurrentLeagueIds"]],
        ["ApiFootballFixtureProvider",["fetchCandidateTeams"]]]},
  {"k":"fail","t":"후보·대회 조회 실패면 그 선수는 pending","s":"요청 안에서 3회(1초·3초) 재시도한 뒤에도 실패 · 그 선수의 소속·경기·명단은 그대로",
   "r":"30분 뒤 실패분 재시도가 그 선수만 다시 돌린다. 다른 선수는 이번 회차에서 계속 진행된다",
   "g":[["ApiFootballFixtureProvider",["fetchWithRetry"]],["APIbasedSyncService",["retryPendingPlayers"]]]},
  {"k":"fail","t":"일일 한도 초과면 그날 전부 정지","s":"HTTP 200 + errors.requests · 이 회차를 중단한다",
   "r":"다음 UTC 00:00에 플래그가 풀린다. 그때까지 경기 등록·라이브 폴링·정산 마지막 확인이 모두 멈추고 어드민에게 알린다",
   "g":[["ApiFootballFixtureProvider",["validateResponse"]],["APIbasedSyncService",["pauseForRequestLimit"]],["FeedAdminAlertService",["alert"]]]}],

 [{"k":"calc","t":"지원 정규리그에 참가 중인 후보만 남긴다","s":"현재 참가 대회와 지원 정규리그가 겹치지 않는 팀은 뺀다 · 일정이 있든 없든, 후보 순서가 어떻든 상관없다",
   "g":[["CurrentClubSelector",["filterSupportedCandidates","hasSupportedLeague"]]]}],

 [{"k":"ext","t":"두 팀 이상 남으면 각 팀의 현재 명단에 이 선수가 있는지 본다","s":"/players/squads?team · 명단에 없는 팀은 후보에서 뺀다 · 같은 팀 명단은 회차 안에서 한 번만 묻는다",
   "g":[["ApiFootballListingDataProvider",["inspectCurrentClub","fetchCurrentSquadPlayerIds"]]]},
  {"k":"fail","t":"명단 조회가 실패하면 그 선수는 pending","s":"빈 명단(정상 미포함)과 조회 실패를 구분한다 · 실패를 미포함으로 바꾸지 않는다",
   "r":"30분 뒤 재시도에서 다시 판정한다",
   "g":[["ApiFootballListingDataProvider",["fetchCurrentSquadPlayerIds"]]]}],

 [{"k":"calc","a":"branch","q":"남은 후보는?","e":"한 팀","t":"그 팀으로 확정한다",
   "s":"이 단계까지 온 후보가 하나면 바로 선택",
   "g":[["CurrentClubSelector",["selectConfirmedClub"]]]},
  {"k":"calc","e":"같은 구단 여러 팀","t":"Opta 순위가 높은 팀으로 확정한다",
   "s":"1군과 B팀처럼 확인된 같은 구단 묶음에 모두 있을 때만 · 순위 누락이나 동률이면 미확정으로 남긴다(이적 단계로 넘기지 않는다)",
   "g":[["CurrentClubSelector",["selectConfirmedClub","minimumSupportedRank"]]]},
  {"k":"ext","e":"서로 다른 구단","t":"이적 기록의 가장 최근 이동으로 고른다",
   "s":"/transfers · 오늘 이전 이동 중 가장 최근 날짜가 하나로 정해지고, 그 도착 팀이 후보에 있을 때만 · 같은 날 상충 이동이면 미확정",
   "g":[["CurrentClubSelector",["requiresTransferCheck","selectByTransfers"]],["ApiFootballListingDataProvider",["fetchTransfers"]]]}],

 [{"k":"calc","t":"자동으로 못 정했으면 기존 소속이 후보에 있는지 본다","s":"모든 조회가 성공했는데 미확정일 때만 · 기존 팀이 이번 후보 안에 있으면 그대로 유지한다 · 새 이적이 확정되면 그쪽이 항상 먼저다",
   "g":[["ApiFootballListingDataProvider",["fetchCurrentClub"]]]},
  {"k":"fail","t":"기존 소속도 후보에 없으면 보류한다","s":"그 선수의 소속·경기·명단은 손대지 않는다",
   "r":"그 선수는 pending으로 남아 30분마다 다시 판정한다. 관리자가 후보 목록을 보고 소속을 직접 바꿀 수 있다",
   "g":[["APIbasedSyncService",["synchronize"]],["AdminPlayerController",["getCurrentClubCandidates","changeCurrentClub"]]]}],

 [{"k":"out","t":"선수 소속과 팀의 정규리그를 갱신한다","s":"팀·포지션·사진 · 판정을 시작할 때 본 팀과 지금 DB 팀이 다르면 그 선수는 실패로 남긴다",
   "g":[["Player",["updateCurrentProfile"]],["APIbasedSyncService",["updateTeamCurrentLeague"]],
        ["ApiFootballListingDataProvider",["resolveCurrentLeagueId"]]]}],

 [{"k":"ext","t":"확정한 팀마다 7일 일정을 받는다","s":"같은 팀은 한 번만 · 분류 표에 있는 대회 경기만 남긴다(EXCLUDED_FROM_ES0 분류도 남는다)",
   "g":[["ApiFootballFixtureProvider",["fetchUpcomingByTeam"]],["CompetitionClassificationRepository",["findAll"]]]},
  {"k":"fail","t":"일정 조회에 실패한 팀이 있으면 그 팀 선수는 pending","s":"소속 갱신은 이미 끝났고 경기·명단 정리는 이번 회차에서 하지 않는다",
   "r":"30분 뒤 재시도가 그 선수만 다시 돌린다",
   "g":[["APIbasedSyncService",["synchronize","retryPendingPlayers"]]]}],

 [{"k":"calc","t":"남은 SCHEDULED 경기 명단을 새 소속으로 고친다","s":"이번 회차에 실패한 선수가 하나도 없을 때만 · 경기마다 따로 잠그고 다시 확인한다",
   "g":[["APIbasedSyncService",["updateScheduledFixtureRosters","rosterEntryFor"]],["FixtureRosterService",["replaceRoster"]]]},
  {"k":"fail","t":"명단이 하나도 안 남으면 경기를 지운다","s":"선수 팀 번호가 그 경기 홈·원정과 하나도 안 맞는 경우 · 관리자가 확정한 경기는 정리 대상에서 빠진다",
   "r":"일정 변경 이벤트가 나가 30분 전 예약도 취소된다. 다시 들어오려면 다음 00:00에 그 경기가 다시 잡히거나 관리자가 경기 번호로 다시 등록해야 한다",
   "g":[["FixtureRepository",["delete"]],["APIbasedSyncService",["rosterEntryFor"]]],
   "j":"관리자가 경기·명단을 확정한다"}],

 [{"k":"out","t":"경기를 등록하거나 갱신한다","s":"없으면 공통 저장 · 있으면 대진·킥오프 갱신 · API가 LIVE라도 w 없으면 상태를 안 올린다 · 종료·정산 쪽 경기는 건드리지 않는다",
   "g":[["APIbasedSyncService",["upsertFixture","applyPolledStatus"]],["FixtureSaveService",["register"]]]},
  {"k":"out","t":"명단을 통째로 다시 만든다","s":"그 경기 홈·원정 팀으로 확정된 상장 선수만 · 확정 표시가 없는 경기만",
   "g":[["APIbasedSyncService",["rosterEntries","upsertFixture"]],["FixtureRosterService",["replaceRoster"]]]},
  {"k":"nu","t":"관리자가 확정한 명단은 그대로 둔다","s":"명단 교체 한 곳만 건너뛴다 · 대진·킥오프·상태 갱신은 그대로 돈다",
   "g":[["Fixture",["confirmManualRoster"]],["APIbasedSyncService",["upsertFixture"]]],
   "j":"관리자가 경기·명단을 확정한다"}],

 [{"k":"live","t":"킥오프나 상태가 바뀐 경기는 30분 전 예약을 다시 잡는다","s":"경기 저장이 FixtureScheduleChangedEvent를 남기고, 커밋된 뒤에 예약기가 DB에서 경기를 다시 읽어 잡는다",
   "g":[["FixtureScheduleChangedEvent",[]],["FixtureRecheckScheduler",["reschedule","schedule"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"}],
]],

["경기 전 확인 — 킥오프 30분 전", "경기가 등록되면 킥오프 30분 전 한 번을 따로 예약한다. 주기 작업이 아니라 경기마다 잡는 단발 예약이다. 여기서 소속을 다시 보고 odds를 확보한다.", [
 [{"k":"live","t":"경기가 저장·변경되면 예약한다","s":"일정 동기화·관리자 등록·라이브 폴링이 FixtureScheduleChangedEvent를 남긴다 · 커밋된 뒤에 DB에서 경기를 다시 읽고, 같은 경기 예약이 있으면 취소하고 다시 잡는다",
   "g":[["FixtureScheduleChangedEvent",[]],["FixtureRecheckScheduler",["reschedule","schedule","cancel"]]]},
  {"k":"live","t":"서버를 켤 때 SCHEDULED 경기를 전부 다시 예약","s":"메모리 예약은 재기동에 사라진다 · DB 상태로 복구한다",
   "g":[["FixtureRecheckScheduler",["restoreScheduledTasks"]],
        ["FixtureRepository",["findByProviderAndStatusOrderByKickoffAtAscIdAsc"]]]}],

 [{"k":"calc","t":"실행 시각을 정한다","s":"킥오프 −30분 · 그 시각이 이미 지났으면 즉시 실행",
   "g":[["FixtureRecheckScheduler",["schedule"]]]},
  {"k":"fail","t":"킥오프가 이미 지났다 — 예약하지 않는다","s":"재기동이 늦었거나 일정이 당겨진 경우",
   "r":"라이브 폴링이 그 경기를 집는다. odds가 없으면 FT 분기에서 체인이 한 번 더 시도한다",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]]}],

 [{"k":"calc","t":"대상인지 본다","s":"API 경기 · SCHEDULED · 명단이 비어 있지 않을 것 · 한도 정지 중이면 그만둔다",
   "g":[["APIbasedSyncService",["recheckFixture"]]]}],

 [{"k":"ext","t":"명단 선수의 소속을 다시 확인한다","s":"그 선수들만 동기화한다 · 이 과정에서 경기와 명단이 바뀌거나 지워질 수 있다",
   "g":[["APIbasedSyncService",["synchronize"]],["FixtureRosterService",["replaceRoster"]]]},
  {"k":"nu","t":"확정한 명단은 이 재확인에서도 안 덮인다","s":"명단 교체만 건너뛴다 · 확정 경기는 명단이 비어 있어도 이 확인을 계속한다",
   "g":[["APIbasedSyncService",["recheckFixture","upsertFixture"]],["Fixture",["confirmManualRoster"]]],
   "j":"관리자가 경기·명단을 확정한다"},
  {"k":"fail","t":"재확인에 실패한 선수가 있다","s":"경기와 명단은 그대로 두고 그 선수만 실패로 남긴다",
   "r":"5분 뒤에 이 확인을 다시 예약한다. 5분 뒤가 킥오프에 닿으면 더 예약하지 않고 어드민에게 알린다",
   "g":[["FixtureRecheckScheduler",["runPreflight","scheduleRetry"]],["FeedAdminAlertService",["alert"]]]}],

 [{"k":"calc","t":"경기가 아직 SCHEDULED인지 다시 읽는다","s":"방금 동기화가 경기를 지웠거나 상태를 바꿨을 수 있다",
   "g":[["APIbasedSyncService",["recheckFixture"]],["FixtureRepository",["findById"]]]}],

 [{"k":"ext","t":"odds를 확보한다","s":"이미 동결돼 있으면 건너뛴다 · 없으면 체인 한 번",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]]],
   "j":"odds 스냅샷 → 난이도 w"},
  {"k":"fail","t":"odds를 못 받았다 — w 없이 둔다","s":"전원 없음이거나 예외 · 경기는 SCHEDULED 그대로 남는다",
   "r":"어드민에게 알린다. 관리자가 비상문으로 넣거나, 못 넣으면 FT 분기에서 체인이 한 번 더 돈다. 그때도 없으면 종료 처리 뒤 정산 직전 확인에서 보류",
   "g":[["FeedAdminAlertService",["alert"]],["AdminManualFeedController",["snapshotOdds"]]]}],
]],


["라이브 폴링", "관리자가 정한 주기마다. 조회 대상은 LIVE 전체와 킥오프 폴링 주기(최소 1분) 전까지 온 SCHEDULED다. 상태·이벤트·선수 스탯을 한 응답에서 받아 상태로 갈라진다.", [
 [{"k":"live","t":"설정 주기마다 깨어난다","s":"한도 정지 중이면 아무것도 안 하고 끝난다",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]],["APIbasedSyncService",["isRequestLimitPaused"]]]}],

 [{"k":"calc","t":"조회 대상을 고른다","s":"API 경기 중 LIVE 전체 + 킥오프 폴링 주기(최소 1분) 전까지 온 SCHEDULED · w 유무는 안 본다 · VOID·FINISHED는 안 든다",
   "g":[["FixtureRepository",["findPollingCandidates"]]]}],

 [{"k":"ext","t":"경기 20개씩 묶어 조회한다","s":"상태·이벤트·스탯이 한 응답에",
   "g":[["ApiFootballFixtureProvider",["fetchByIds"]]]},
  {"k":"fail","t":"조회 자체가 실패 — 이번 틱 통째로 건너뜀","s":"경기별 처리 바깥이라 상태·이벤트·스탯 아무것도 저장되지 않는다",
   "r":"다음 폴링 틱에 같은 대상을 다시 조회한다. 그동안 봇은 새 이벤트 없이 DB만 보고 거래한다",
   "g":[["ApiFootballFixtureProvider",["fetchWithRetry"]]]},
  {"k":"fail","t":"한도 초과 — 자정까지 폴링 정지","s":"플래그를 켜고 이번 틱을 끝낸다",
   "r":"다음 UTC 00:00에 풀린다. 진행 중이던 경기는 상태가 멈춘 채 남고, 복구 뒤 첫 틱이 FT까지 한 번에 처리한다",
   "g":[["APIbasedSyncService",["pauseForRequestLimit"]]]},
  {"k":"fail","t":"응답에 그 경기만 없다","s":"묶음은 왔는데 그 경기가 빠짐 · 로그만 남기고 넘어간다",
   "r":"다음 폴링 틱에 다시. 같은 묶음의 다른 경기는 그대로 처리된다",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]]}],

 [{"k":"calc","t":"경기 하나씩 상태로 나눈다","s":"경기 하나가 트랜잭션 하나 · 하나가 실패해도 나머지는 계속",
   "g":[["LiveEventPollingScheduler",["pollFixture"]]]}],

 [{"k":"calc","a":"branch","q":"API가 준 경기 상태는?","e":"NS · 시작 전","t":"아직 시작 전","s":"대진·킥오프만 갱신하고 다음 틱",
   "g":[["Fixture",["updateFromApi"]]]},
  {"k":"calc","e":"1H·HT·2H · 진행 중","t":"진행 중 — LIVE로 올리고 평점·이벤트","s":"사건은 경기 트랜잭션 안에서 DB에 · 평점은 스탯 DB에 쓰지 않고, 그 트랜잭션이 커밋된 뒤에만 봇 메모리에 넣는다",
   "g":[["Fixture",["markLive"]],["ApiFootballEventProvider",["ingestSnapshot"]],
        ["LiveEventPollingScheduler",["pollStats","pollLiveFixtures"]],["BotInputLifecycle",["updateRating"]]],
   "j":"한 응답이 사건과 평점으로 갈라진다"},
  {"k":"fail","e":"진행 중 · w 없음","t":"진행 중인데 w가 없다 — 아무것도 안 한다","s":"상태도 안 올리고 평점·이벤트도 안 넣는다",
   "r":"다음 틱에 또 본다. FT가 될 때까지 이 상태로 남고, FT 분기에서 체인이 한 번 더 돈다",
   "g":[["LiveEventPollingScheduler",["pollFixture"]]]},
  {"k":"fail","e":"진행 중 · 스탯 실패","t":"진행 중 스탯 변환 실패 — 이벤트는 계속","s":"평점만 못 넣고 이벤트 저장은 그대로 진행한다",
   "r":"다음 틱에 다시 받는다. 저장용 스탯이 아니라 봇 평점이라 DB에는 영향이 없다",
   "g":[["LiveEventPollingScheduler",["pollStats"]]]}],

 [{"k":"calc","t":"API가 연기·취소·몰수를 주면 VOID","s":"자동 정산에서 빠진다 · 커밋 뒤 그 경기의 봇 평점 기억을 바로 지운다",
   "g":[["Fixture",["markVoid"]],["BotInputLifecycle",["clearFixture"]]]},
  {"k":"fail","t":"VOID가 되면 폴링 대상에서 빠진다","s":"조회 조건이 LIVE·SCHEDULED뿐이라 다시 조회되지 않는다",
   "r":"매일 00:00 동기화가 그 경기를 다시 만나 API가 시작 전·진행 중을 주면 SCHEDULED로 되돌아온다. API가 계속 종료를 주면 되돌아오지 않는다",
   "g":[["APIbasedSyncService",["upsertFixture","applyPolledStatus"]],["Fixture",["restoreScheduled"]]]}],

 [{"k":"calc","t":"종료 — odds부터 본다","s":"w가 없으면 체인 한 번 · 받으면 계속 진행",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]]]},
  {"k":"fail","t":"FT인데 전원 없음 — 알리고 종료 처리는 계속","s":"난이도를 정할 수 없어 지금은 배당을 계산할 수 없다",
   "r":"FINISHED까지는 그대로 간다. 유예 뒤 정산 직전 확인에서 odds가 여전히 없으면 보류된다",
   "g":[["FeedAdminAlertService",["alert"]]],
   "j":"정산 보류·해제"},
  {"k":"fail","t":"FT인데 odds 호출이 예외 — 이번 틱 중단","s":"FINISHED로 올리지 않고 그대로 둔다",
   "r":"다음 폴링 틱에 다시 FT 분기로 들어온다",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]]]}],

 [{"k":"out","t":"FT 스탯·이벤트를 저장한다","s":"명단에 있고 응답에 없는 선수는 결장 0점 행",
   "g":[["LiveEventPollingScheduler",["pollStats"]],["StatIngestService",["ingest"]],
        ["ApiFootballEventProvider",["ingestSnapshot"]]]},
  {"k":"fail","t":"FT 스탯이 통째로 비어 있다 — 트랜잭션 롤백","s":"명단 전원이 결장 0점으로 확정되는 것을 막는다 · 상태도 안 바뀐다",
   "r":"다음 폴링 틱에 FT 분기를 다시 탄다. 응답이 계속 비면 종료되지 않은 채로 남는다",
   "g":[["LiveEventPollingScheduler",["pollStats"]]]}],

 [{"k":"out","t":"FINISHED로 바꾸고 보유량을 얼린다","s":"finishedAt = 지금 · 명단 전원의 FT 시점 보유 수량",
   "g":[["EventIngestService",["onFullTime"]],["Fixture",["finish"]],["DividendService",["onFullTime"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"calc","t":"커밋 뒤 마지막 평점을 봇에 넘기고 정리 대기로 표시한다","s":"FT 평점도 봇 메모리에 넣는다 · 바로 지우지 않고 최소 5분 남겨, 반응이 늦은 봇도 마지막 평점을 보게 한다",
   "g":[["BotInputLifecycle",["updateRating","markFixtureClosing"]]],
   "j":"봇 기억 — 언제 생기고 언제 지워지나"}],
]],


["경기 종료 → 배당", "FT 처리부터 지급까지. FT 때 한 번 저장하고, 유예 하루 뒤 마지막으로 한 번 더 받아 그 값으로 지급한다.", [
 [{"k":"out","t":"FT 처리 — 상태와 보유량을 확정한다","s":"이미 FINISHED거나 보류 중이면 아무것도 하지 않는다",
   "g":[["EventIngestService",["onFullTime"]],["Fixture",["finish"]]]}],

 [{"k":"out","t":"명단 전원의 FT 시점 보유 수량을 저장한다","s":"이 수량이 지급 기준 · 이후 매매는 배당을 바꾸지 않는다",
   "g":[["DividendService",["onFullTime"]],["FixtureRosterService",["findRoster"]],
        ["DividendEntitlementRepository",["save"]]]},
  {"k":"fail","t":"명단에 없는 선수는 여기서 빠진다","s":"스탯이 저장돼 있어도 보유 수량 행이 만들어지지 않는다",
   "r":"자동으로 채우는 경로가 없다. 이미 FINISHED면 이 단계를 다시 돌릴 수도 없다",
   "g":[["FixtureRosterService",["findRoster"]]],
   "j":"종료 뒤 누락 선수 보완"}],

 [{"k":"live","a":"none","t":"1분마다 정산 대상을 본다","s":"마지막 확인에 실패한 경기는 5분 뒤에 다시 본다",
   "g":[["FixtureSettlementScheduler",["tick"]]]}],

 [{"k":"calc","t":"유예 하루가 지났는지 본다","s":"finishedAt + 1,440분 · 보류 중인 경기는 조회에서 빠진다",
   "g":[["FixtureSettlementService",["findDueFixtureIds"]],["FixtureRepository",["findByStatusAndFinishedAtBefore"]]],
   "j":"정산 보류·해제"}],

 [{"k":"calc","a":"branch","q":"그 경기에 odds가 있나?","e":"있다","t":"마지막 확인으로 넘어간다","s":"수기·리플레이는 등록할 때 odds가 필수라 늘 이쪽이다",
   "g":[["FixtureSettlementService",["finalCheck"]]]},
  {"k":"calc","e":"없다","t":"정산하지 않고 보류한다","s":"경기 행을 잠근 뒤 다시 보고 보류 · 관리자에게 알린다",
   "g":[["FixtureSettlementService",["finalCheck","holdFixtureWithoutOdds"]],["Fixture",["holdSettlement"]],
        ["FeedAdminAlertService",["alert"]]],
   "j":"정산 보류·해제"}],

 [{"k":"ext","t":"마지막 확인 — 스탯·이벤트를 한 번 더 받는다","s":"API 경기만 · 20개씩 묶어 한 번 · 경기 하나가 트랜잭션 하나 · 수기·리플레이는 건너뛴다",
   "g":[["FixtureSettlementService",["finalCheck","finalCheckFixture"]],
        ["ApiFootballFixtureProvider",["fetchByIds"]],["ApiFootballMatchStatProvider",["normalize"]],
        ["StatIngestService",["ingest"]],["ApiFootballEventProvider",["ingestSnapshot"]]]},
  {"k":"fail","t":"API 장애 · 빈 스탯 — 저장 없이 실패","s":"빈 목록을 저장하면 명단 전원이 결장 0점이 된다",
   "r":"5분 뒤 정산 틱에 이 경기만 다시 확인한다. 성공할 때까지 FINISHED로 남는다",
   "g":[["ApiFootballFixtureProvider",["fetchByIds"]],["StatIngestService",["ingest"]]]},
  {"k":"fail","t":"응답이 종료 상태가 아니다 — 정산 안 함 + 알림","s":"저장도 하지 않는다 · 희귀한 경우",
   "r":"5분 뒤 다시 확인한다. 계속 그러면 관리자가 보류로 묶고 판단한다",
   "g":[["FixtureSettlementService",["finalCheckFixture"]],["FeedAdminAlertService",["alert"]]]},
  {"k":"fail","t":"한도 정지 중 — 정산도 멈춘다","s":"API 경기는 확인도 정산도 건너뛴다 · 수기·리플레이는 그대로 정산된다",
   "r":"다음 UTC 00:00에 풀리면 확인 → 정산. 배당이 최대 하루 늦어진다",
   "g":[["APIbasedSyncService",["isRequestLimitPaused","pauseForRequestLimit"]]]}],

 [{"k":"calc","t":"확인을 통과한 경기만 정산한다","s":"FINISHED가 아니면 아무것도 하지 않는다 · 보류·정산 완료는 여기서 걸러진다",
   "g":[["FixtureSettlementService",["settleFixture"]]]}],

 [{"k":"calc","t":"선수별 스탯을 읽어 점수 S를 낸다","s":"마지막 확인으로 덮은 행 · 결장은 0분 · 평점 6.500",
   "g":[["PlayerMatchStatRepository",["findByFixtureIdAndPlayerId"]],["StatScoreCalculator",["calculateMilli"]]]},
  {"k":"calc","t":"주당 배당을 계산한다","s":"S × w(홈·원정 중 하나) × D · 이미 지급한 선수는 건너뛴다",
   "g":[["DividendService",["settle"]],["DividendPayoutRepository",["existsByFixtureIdAndPlayerId","save"]]]}],

 [{"k":"out","t":"FT 시점 보유자에게 지급한다","s":"저장해 둔 수량 기준 · 회원 번호 순으로 락 · 주당 배당이 0이면 지급 기록만 남기고 입금·거래 기록은 건너뛴다",
   "g":[["DividendEntitlementRepository",["findByFixtureIdAndPlayerId"]],["Wallet",["deposit"]],
        ["AccountTransactionService",["record"]]]},
  {"k":"fail","t":"지급 도중 예외 — 경기 전체 롤백","s":"경기 하나가 트랜잭션 하나라 절반만 지급된 상태가 남지 않는다",
   "r":"FINISHED로 남아 다음 1분 틱에 다시 시도한다. 반복 실패하면 관리자가 보류로 묶는다",
   "g":[["FixtureSettlementService",["settleFixture"]]]}],

 [{"k":"out","t":"경기를 정산 완료로 닫는다","s":"SETTLED · 이후 자동 정산 대상에서 빠진다",
   "g":[["Fixture",["markSettled"]]]}],
]],


["봇 틱", "봇 쪽 흐름의 출발점. 5초마다 활성 봇을 한 바퀴 돈다. 봇마다 스레드를 띄우거나 재우지 않는다. 스레드 하나가 순서대로 돌고, 반응 지연은 볼 수 있는 자료를 걸러서 만든다. 봇은 세 갈래로 나뉜다. 가격표가 있는 시장조성봇과 전망이 있는 실적봇은 걸어 둔 주문을 맞추고, 모멘텀·공포형은 판단을 DB에 남긴 뒤 따로 접수하며, 가격표 없는 옛 시장조성봇만 틱마다 취소하고 다시 낸다.", [
 [{"k":"live","t":"5초마다 깨어난다","s":"앞 회차가 끝난 뒤 5초 · 서버 기동 3초 뒤 첫 회차",
   "g":[["BotEngine",["tick"]]]}],

 [{"k":"calc","t":"① 활성 봇 목록을 읽는다","s":"ACTIVE인 봇만 · 은퇴(RETIRED)한 봇은 목록에 없다",
   "g":[["BotConfigRepository",["findAllByStatusOrderByBotIdAsc"]]]}],

 [{"k":"calc","t":"② 끝난 경기의 평점 기억을 먼저 비운다","s":"보존 5분이 지났고, 그 경기 평점을 아직 안 본 활성 공포형 봇이 없을 때만 · 전체 활성 봇을 아는 이 자리에서만 한다",
   "g":[["BotInputLifecycle",["clearExpiredClosingFixtures","fixtureObserved"]]],
   "j":"봇 기억 — 언제 생기고 언제 지워지나"}],

 [{"k":"calc","t":"③ 이번 회차에 모두가 같이 볼 자료를 한 번에 만든다",
   "s":"현금·보유량·최근 체결가·값 이력·사건·평점·실적봇 기대치 · 봇 수만큼 DB를 다시 읽지 않는다 · 활성 봇이 없어도 읽는다(값 이력 비우기 담당)",
   "g":[["BotContextFactory",["loadTickSnapshot"]],["BotInputLifecycle",["snapshotRatings","captureReferencePriceHistory"]],
        ["WalletRepository",["findAllById"]],["HoldingRepository",["findByMemberIdInAndPlayerIdIn"]]],
   "j":"새 정보가 봇에게 닿기까지"}],

 [{"k":"calc","t":"④ 순회 시작점을 한 칸 옮긴다","s":"같은 봇이 매번 먼저 주문해 값 우선순위를 독점하지 않게 · 무작위로 섞으면 리플레이가 재현되지 않아 쓰지 않는다",
   "g":[["BotEngine",["tick"]]]},
  {"k":"calc","t":"LOW 설정값을 이번 회차에 한 번만 읽는다","s":"참여 주기와 수량 배율 · LOW 종목이 없으면 읽지 않는다",
   "g":[["MarketConfigService",["getLong"]]]}],

 [{"k":"calc","t":"⑤ 가격표가 있는 종목과 실적봇 전망을 한 번에 준비한다","s":"시장조성봇 가격표 상태 행이 있는 종목 · 실적봇마다 FT 최종 스탯으로 접은 전망",
   "g":[["MarketMakerStateRepository",["findAllById"]],["ValueTradingCycleService",["loadForecasts"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"calc","a":"branch","q":"이 봇은 어느 흐름을 타나?","e":"종목 OFF · 가격표도 전망도 없다","t":"⑥ 취소만 하고 넘어간다",
   "s":"종목 단위 스위치 · 봇 개개의 ACTIVE·RETIRED와는 다른 칸이다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["cancelActiveOrders"]]]},
  {"k":"calc","e":"가격표가 있는 시장조성봇","t":"⑦ 호가를 정합화한다","s":"틱마다 지우지 않는다 · LOW 샘플링·수량 배율을 적용하지 않는다 · 외부 주문이 없어도 상장 직후·재시작·강도 전환·배당으로 바뀐 자산이 여기서 호가가 된다",
   "g":[["MarketMakerStrategy",["managesOrders","manageOrders"]],["BotOrderService",["manageMarketMakerOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"},
  {"k":"calc","e":"전망이 있는 실적봇","t":"⑧ 회차를 판단한다","s":"LOW면 재고 0일 때 은퇴 · 참여 회차가 아니면 주문을 그대로 두고 넘어간다 · 새 매수 예산에 LOW 배율을 곱한다",
   "g":[["ValueInvestorStrategy",["managesOrders","manageOrders","retire"]],["ValueTradingCycleService",["evaluate","retire"]]],
   "j":"실적봇 — 전망과 매매 회차"},
  {"k":"calc","e":"모멘텀·공포형","t":"⑨ 판단과 접수를 나눠 한다","s":"틱마다 미리 취소하지 않는다 · 근거가 살아 있는 주문은 그대로 둔다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["evaluateBotDecision","submitBotSignal"]]]},
  {"k":"calc","e":"가격표 없는 옛 시장조성봇","t":"⑬ 옛 흐름으로 간다","s":"취소부터 하고 의도를 새로 낸다",
   "g":[["BotEngine",["tick","resolveStrategy"]]]}],

 [{"k":"fail","a":"none","t":"⑦·⑧·⑨에서 예외가 나면 그 봇만 건너뛴다","s":"그 트랜잭션만 되돌리고 로그를 남긴다 · 순회는 계속된다",
   "r":"5초 뒤 회차에서 같은 흐름을 처음부터 다시 판단한다. 접수만 실패한 모멘텀·공포형 의도는 PENDING으로 남아 다음 회차에 다시 접수한다",
   "g":[["BotEngine",["tick"]]]}],

 [{"k":"calc","a":"branch","q":"⑨ 모멘텀·공포형 · 종목 세기는?","e":"OFF","t":"평가하지 않는다",
   "s":"이 자리에서 취소하지 않는다 · 남은 주문은 강도를 바꿀 때의 일괄 취소와 10초 청소기가 걷는다 · 접수 단계에서도 봇 주문은 거절된다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["cancelActiveBotOrders","cancelExpiredBotOrders"]]]},
  {"k":"calc","e":"LOW · 재고 0","t":"주문을 취소하고 은퇴한다","s":"예약까지 합친 재고가 0일 때 · RETIRED로 바꾼다",
   "g":[["BotEngine",["isHoldingEmpty"]],["BotOrderService",["cancelActiveOrders"]],["BotConfig",["retire"]]]},
  {"k":"calc","e":"LOW · 참여 회차 아님","t":"기존 근거만 검사한다","s":"새 기회는 만들지 않는다 · 근거가 사라진 주문은 이때도 취소된다",
   "g":[["BotEngine",["isEvaluationTurn"]],["BotOrderService",["evaluateBotDecision"]]]},
  {"k":"calc","e":"HIGH · LOW 참여 회차","t":"새 기회까지 판단한다","s":"LOW면 새 근거의 수량·예산에 배율을 곱한다",
   "g":[["BotOrderService",["evaluateBotDecision","prepareNewSignals"]]]}],

 [{"k":"out","t":"⑩ 선수 락 아래 최신 자산으로 판단하고 결과를 커밋한다","s":"근거가 사라진 주문 취소 → 상태·관측·새 근거 저장이 한 트랜잭션 · 새 근거는 반대 호가를 보고 지정가를 미리 정한다",
   "g":[["BotOrderService",["evaluateBotDecision","applyBotDecision"]],["BotContextFactory",["createForOrderDecision"]],
        ["BotStrategy",["evaluate"]],["BotDecisionService",["saveDecision"]],["BotOrderPriceCalculator",["selectPrice"]]],
   "j":"전략 넷은 무엇을 보고 정하나"},
  {"k":"calc","t":"커밋된 뒤에만 평점을 본 것으로 표시한다","s":"판단이 롤백되면 같은 평점을 다음 회차에 다시 본다",
   "g":[["BotOrderService",["afterCommit"]],["BotInputLifecycle",["markRatingObserved"]]]}],

 [{"k":"out","t":"⑪ PENDING 의도를 하나씩 따로 접수한다","s":"의도마다 트랜잭션 하나 · 한 의도의 실패가 다른 의도를 막지 않는다 · 매칭 전에 주문과 근거를 잇는다",
   "g":[["BotOrderService",["submitBotSignal"]],["OrderService",["checkOrderSubmission","placeOrder"]]],
   "j":"주문 접수 → 체결"},
  {"k":"fail","t":"⑫ 정상 거절이면 접수하지 않는다","s":"잔액 부족 같은 사유를 예약 전에 판정한다 · 공포형은 근거를 REJECTED로, 모멘텀은 PENDING으로 둔다 · 공포형은 같은 방향 활성 근거가 3건이면 거절",
   "r":"모멘텀 의도는 다음 회차에 다시 접수를 시도한다. 공포형은 그 근거를 끝낸다",
   "g":[["BotOrderService",["submitBotSignal"]],["BotOrderSignal",["reject"]]]}],

 [{"k":"doc","t":"설계 문서와 다른 곳 — 자산을 읽는 시점",
   "s":"문서: 봇마다 자기 주문을 취소한 직후의 가용 자산으로 계산한다. 코드: 모멘텀·공포형·시장조성봇·실적봇은 선수 락을 잡고 지갑·보유 행을 다시 읽는다 · ⑬ 옛 흐름만 회차 시작에 한 번 읽은 값(잠긴 몫 포함)을 쓴다",
   "g":[["BotContextFactory",["loadTickSnapshot","create"]],["BotEngine",["tick"]]]}],

 [{"k":"out","t":"⑬ 옛 흐름 — 자기 미체결 주문을 먼저 취소한다","s":"취소가 먼저여야 예약이 풀린 자산으로 수량을 잡는다 · 순서가 뒤집히면 호가가 깜빡인다",
   "g":[["BotOrderService",["cancelActiveOrders"]],["OrderService",["cancelActiveOrders"]],
        ["Wallet",["releaseReserved"]],["Holding",["releaseReserved"]]]},
  {"k":"fail","t":"취소가 실패하면 이 봇만 이번 회차를 건너뛴다","s":"예약이 남은 자산으로 계산하면 수량이 틀어진다 · 다른 봇의 순회는 멈추지 않는다",
   "r":"5초 뒤 회차에서 다시 취소부터 시작한다. 이번 회차에 정보를 본 것으로 기록하지도 않는다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["cancelActiveOrders"]]]}],

 [{"k":"calc","a":"branch","q":"이 종목의 봇 세기 설정은?","e":"OFF","t":"취소만 하고 끝낸다",
   "s":"평가하지 않는다",
   "g":[["BotEngine",["tick"]]]},
  {"k":"calc","e":"LOW","t":"은퇴 조건과 이번 회차 참여 여부를 본다",
   "s":"취소로 예약을 푼 뒤라야 재고가 정말 0인지 보인다 · 재고가 0이면 RETIRED로 바꾸고 끝낸다 · 참여 회차가 아니면 평가하지 않는다",
   "g":[["BotEngine",["isHoldingEmpty","isEvaluationTurn"]],["BotConfig",["retire"]]]},
  {"k":"calc","e":"HIGH","t":"매 회차 평가한다","s":"수량도 줄이지 않는다",
   "g":[["BotEngine",["tick"]]]}],

 [{"k":"doc","a":"none","t":"설계 문서와 다른 곳 — 참여하지 않는 LOW 봇의 호가",
   "s":"문서: 그 회차에 평가하지 않는 LOW 봇의 호가는 살려 둔다. 코드: 모멘텀·공포형과 실적봇은 그대로 두지만, ⑬ 옛 흐름은 취소를 먼저 하므로 참여하지 않는 회차에도 호가가 걷힌다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["cancelActiveOrders"]]]},
  {"k":"doc","t":"설계 문서와 다른 곳 — 은퇴 조건",
   "s":"문서: 재고 0 + 활성 주문 0건 + 잠긴 현금 0을 모두 만족할 때, 시장조성봇은 제외. 코드: 예약 포함 재고 0 하나만 본다 · 실적봇 은퇴도 같은 판정이다 · 가격표가 있는 시장조성봇은 은퇴 판정을 타지 않지만, 가격표가 없는 옛 시장조성봇은 탄다",
   "g":[["BotEngine",["isHoldingEmpty"]],["BotConfig",["retire"]]]}],

 [{"k":"calc","t":"참여하는 봇에게 이번에 볼 수 있는 것만 골라 넘긴다",
   "s":"회차 시작 자산 · 기준값과 값 이력",
   "g":[["BotContextFactory",["create"]],["BotContext",[]]],
   "j":"새 정보가 봇에게 닿기까지"}],

 [{"k":"calc","t":"전략이 주문 의도를 만든다","s":"아직 주문이 아니다. 방향·값·수량을 담은 의도다",
   "g":[["BotStrategy",["evaluate"]],["OrderIntent",[]]],
   "j":"전략 넷은 무엇을 보고 정하나"}],

 [{"k":"calc","t":"LOW면 수량을 배율만큼 줄인다","s":"기본 50% · 줄인 결과가 0주면 내지 않는다(관망이지 실패가 아니다) · 모멘텀·공포형 새 근거도 같은 내림이고 0주면 SKIPPED",
   "g":[["BotEngine",["tick"]],["MarketConfigService",["getLong"]]]},
  {"k":"doc","t":"설계 문서와 다른 곳 — 줄여서 1주가 안 될 때",
   "s":"문서: 1주 이상이던 주문은 max(1, 내림)으로 최소 1주를 남긴다. 코드: 내림만 하므로 1주짜리 주문은 0주가 되어 사라진다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["prepareNewSignals"]]]}],

 [{"k":"out","t":"유저와 같은 문으로 주문을 낸다","s":"봇 전용 경로는 없다 · 의도 한 건마다 한 번씩 · 옛 시장조성봇은 post-only 문",
   "g":[["OrderService",["placeOrder","placePostOnlyOrder"]]],
   "j":"주문 접수 → 체결"},
  {"k":"fail","t":"주문이 거절된다","s":"값 밴드 밖 · 잔액 부족 · 자전 거래 · 종목 OFF · 이 봇의 남은 의도는 계속 낸다",
   "r":"거절 이유를 로그로 남긴다",
   "g":[["OrderService",["placeOrder"]]]},
  {"k":"fail","t":"봇 하나의 평가가 예외로 끝난다","s":"그 봇만 건너뛰고 순회는 계속된다 · 주문 거절과는 다른 실패다",
   "r":"5초 뒤 회차에서 이 봇을 다시 평가한다. 전략 이름이 잘못된 설정은 봇별 격리 밖에서 예외가 나 그 회차의 남은 순회까지 멈춘다",
   "g":[["BotEngine",["tick","resolveStrategy"]]]}],

 [{"k":"live","a":"none","t":"따로 도는 것 — 10초마다 봇 주문을 청소한다",
   "s":"봇 틱의 마지막 단계가 아니라 별개 주기 작업이다 · OFF·은퇴 봇의 잔량은 나이와 상관없이 걷는다 · 그 밖에는 접수 60초가 지난 미관리 주문만 · 근거에 연결된 모멘텀·공포형 주문, 가격표 시장조성봇 호가, 실적봇 회차 주문은 나이만으로 걷지 않는다",
   "g":[["BotOrderCleanupScheduler",["tick"]],["OrderRepository",["findExpiredBotOrderOwners"]],
        ["BotOrderService",["cancelExpiredBotOrders"]],["OrderService",["cancelOrder"]]]}],
]],

["odds 스냅샷 → 난이도 w", "수기·리플레이는 등록과 함께 온다(없으면 등록 거부). API는 킥오프 30분 전 + FT 때 한 번 더. 체인 결과는 받음·전원 없음·예외 셋이고 결과마다 가는 곳이 다르다.", [
 [{"k":"nu","t":"수기 — 등록 요청에 odds가 같이 온다","s":"같은 트랜잭션 · odds 없으면 등록 거부",
   "g":[["AdminFixtureController",["registerManualFixture"]],["ManualSyncService",["registerFixture"]]]},
  {"k":"nu","t":"리플레이 — 파일 odds 블록","s":"등록 직후 이어서 동결 · 블록 없으면 등록 거부",
   "g":[["ReplayBasedSyncService",["prepareFromFixtureFile"]],
        ["ReplayFixtureOddsProvider",["readFromFixtureFile"]]]},
  {"k":"live","t":"API — 킥오프 30분 전에 받는다","s":"소속 재확인 뒤 · 이미 동결돼 있으면 건너뜀",
   "g":[["FixtureRecheckScheduler",["runPreflight"]],["APIbasedSyncService",["recheckFixture"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"}],

 [{"k":"ext","t":"API 경기의 odds 체인","s":"@Order 순서로 첫 non-empty를 쓴다 · 결과는 셋 중 하나",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]],["FixtureOddsProvider",["fetchPreKickoff"]],
        ["ApiFootballFixtureOddsProvider",["fetchPreKickoff"]]]},
  {"k":"nu","t":"비상문 — 관리자가 odds만 넣는다","s":"30분 전에 못 받은 API 경기용",
   "g":[["AdminManualFeedController",["snapshotOdds"]]]}],

 [{"k":"calc","a":"branch","q":"odds 체인 결과는?","e":"받음","t":"받음 — 아래로 진행한다","s":"구현체 하나라도 값을 주면",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]]]},
  {"k":"fail","e":"전원 없음","t":"전원 없음 — 30분 전이면 w 없이 둔다","s":"모든 구현체가 빈 응답 · 재시도 대상이 아닌 4xx도 빈 응답으로 친다",
   "r":"어드민 알림. 경기는 SCHEDULED로 남고 폴링도 계속되지만 상태는 안 올라간다. FT 분기에서 체인이 한 번 더 돈다",
   "g":[["FeedAdminAlertService",["alert"]],["LiveEventPollingScheduler",["pollFixture"]]]},
  {"k":"fail","e":"예외","t":"예외 — 이번만 건너뛴다","s":"연결 오류·타임아웃·408·429·499·5xx만 예외로 친다",
   "r":"30분 전이면 5분 뒤 재확인에서 다시. FT면 다음 폴링 틱에서 다시",
   "g":[["ApiFootballFixtureProvider",["isRetryable"]],["FixtureRecheckScheduler",["scheduleRetry"]]]}],

 [{"k":"out","t":"세 경로가 여기로 모인다","s":"등록과 함께 · 또는 odds만 나중에",
   "g":[["FixtureSaveService",["register","snapshotOdds"]]]}],

 [{"k":"calc","t":"북메이커 마진을 걷어낸다","s":"1/odds 셋을 확률로 · 기대 승점 비율 r",
   "g":[["FixtureWeightCalculator",["calculate"]]]}],

 [{"k":"out","t":"경기 행에 동결한다","s":"홈·원정 w · 출처 · 시각 · API 소스는 킥오프 뒤도 허용 (D36 예외)",
   "g":[["Fixture",["snapshotOdds"]]]}],

 [{"k":"calc","t":"w가 있으면 상태가 올라간다","s":"LIVE로도 FINISHED로도 갈 수 있다",
   "g":[["APIbasedSyncService",["applyPolledStatus"]],["Fixture",["markLive"]]],
   "j":"라이브 폴링"},
  {"k":"calc","t":"배당에서 꺼내 쓴다","s":"홈이냐 원정이냐로 w 하나를 고른다",
   "g":[["DividendService",["settle"]]],
   "j":"경기 종료 → 배당"},
  {"k":"fail","t":"FT까지 w가 없으면 — 체인 마지막 한 번","s":"받으면 FINISHED로 진행한다",
   "r":"전원 없음이면 알리고 종료 처리는 계속한다. 정산 직전 확인에서 odds가 여전히 없으면 보류된다. 예외면 다음 폴링 틱에 다시 FT 분기로 들어온다",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]],["FeedAdminAlertService",["alert"]],
        ["FixtureSettlementService",["holdFixtureWithoutOdds"]]]}],

 [{"k":"nu","t":"VOID가 된 경기는 수기 odds 하나로 되살린다","s":"경기 행을 잠그고 저장과 상태 복구를 한 트랜잭션에서 한다",
   "g":[["AdminManualFeedController",["snapshotOdds"]],["FixtureSaveService",["snapshotOddsAndRestoreVoid"]]]}],

 [{"k":"calc","t":"1. 입력 — 킥오프 뒤에도 받는다","s":"수기도 API와 같은 늦은 출처 · 이미 동결된 odds는 덮지 않고 그 값을 그대로 쓴다",
   "g":[["Fixture",["snapshotOdds"]],["FixtureSaveService",["snapshotOddsAndRestoreVoid"]]]},
  {"k":"calc","t":"2. 저장 — 마진 제거 → w 계산 → 동결","s":"odds가 없던 경기만 여기까지 온다",
   "g":[["FixtureSaveService",["snapshotOdds"]],["FixtureWeightCalculator",["calculate"]]]},
  {"k":"calc","t":"3. VOID면 예정으로 되돌린다","s":"같은 트랜잭션에서 상태만 바꾼다 · VOID가 아니면 상태는 그대로",
   "g":[["Fixture",["restoreScheduled"]]]},
  {"k":"calc","t":"4. 재개 — 다음 폴링 틱부터","s":"조회 대상이 예정·진행 중이라 상태가 돌아와야 다시 든다",
   "g":[["FixtureRepository",["findPollingCandidates"]]],
   "j":"라이브 폴링"}],
]],


["새 정보가 봇에게 닿기까지", "사건과 평점은 들어오는 문이 다르다. 저장됐다고 봇이 바로 보는 것도 아니다 — 봇마다 볼 수 있게 되는 시각이 따로 있고, 실제로 보는 것은 그 뒤 첫 봇 실행 때다.", [
 [{"k":"ext","t":"API·수기·리플레이가 새 정보를 준다","s":"설정 주기 폴링 · 관리자 입력 · 리플레이 1초 틱 · 이 주기는 봇 실행 주기(5초)와 아무 상관이 없다",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"],"alt"],
        ["ManualMatchStatProvider",["submitStats"]],["ReplayProvider",["tick"]]]}],

 [{"k":"out","t":"골·부상 같은 사건은 DB 사건 표로 들어간다","s":"경기·선수·팀 번호가 붙는다 · 정정된 원본은 빼고 말단만 본다",
   "g":[["EventIngestService",["ingest"]],["PlayerMatchEventRepository",["findAll"]],
        ["BotContextFactory",["toEventSnapshot"]]]},
  {"k":"out","t":"라이브 평점은 봇 메모리로 들어간다","s":"경기·선수·스냅샷 번호가 키 · 같은 번호가 다시 오면 처음 값만 남는다 · DB에는 남지 않는다",
   "g":[["BotInputLifecycle",["updateRating"]],["LiveEventPollingScheduler",["pollStats"]]],
   "j":"한 응답이 사건과 평점으로 갈라진다"}],

 [{"k":"calc","t":"봇 실행이 담당 선수·경기와 관련된 것만 고른다","s":"담당 선수의 뉴스와, 담당 선수가 뛰는 경기의 사건 · 그 밖은 아예 보지 않는다",
   "g":[["BotContextFactory",["panicInput","belongsToPlayer","addPlayerFixtures"]]]},
  {"k":"calc","t":"공포형은 이미 본 것을 DB에서 읽는다","s":"판단용 컨텍스트를 만들 때 이 봇이 커밋한 관측(본 평점·사건 키)을 읽는다 · 읽기만 하고 여기서 소비하지 않는다 · 재기동·롤백 뒤에도 같은 판단이 이어진다",
   "g":[["BotContextFactory",["createForOrderDecision","panicInput","observedInputKeys"]]]}],

 [{"k":"calc","t":"볼 수 있게 되는 시각 = 받은 시각 + 기본 대기 + 추가 대기","s":"기본 대기는 전략 성향값(5·15·30·60·120초) · 추가 대기는 봇 번호와 정보 번호로 정해지는 고정값이다",
   "g":[["BotContextFactory",["isVisible","create"]]]}],

 [{"k":"calc","t":"예 — 기본 대기 15초인 봇 셋이 같은 골 소식을 받았다면","s":"추가 대기가 각각 0초·10초·25초면 받은 뒤 15초·25초·40초부터 볼 수 있다 · 실제로 보는 것은 그 시각 이후 첫 봇 실행 때다",
   "g":[["BotContextFactory",["isVisible"]]]},
  {"k":"calc","t":"이 추가 대기를 지터라고 부른다","s":"한 사건에 봇들이 동시에 달려들지 않게 시간에 흩는 값 · 봇마다 기다리는 스레드가 따로 있는 것이 아니라, 실행 때마다 시각만 다시 본다",
   "g":[["BotContextFactory",["isVisible"]]]}],

 [{"k":"doc","a":"none","t":"설계 문서와 다른 곳 — 추가 대기의 폭",
   "s":"문서: 0초 이상 30초 미만(120초에서 줄인 값). 코드: JITTER_RANGE_SECONDS = 60이라 0~59초가 나온다",
   "g":[["BotContextFactory",["create","isVisible"]]]}],

 [{"k":"calc","a":"branch","q":"이 봇이 지금 이 정보를 볼 차례인가?","e":"아직 시각이 안 됐다","t":"이번 회차에는 넘기지 않는다",
   "s":"다음 회차에 시각을 다시 본다 · 건너뛴 회차를 본 것으로 치지 않는다",
   "g":[["BotContextFactory",["isVisible"]]]},
  {"k":"calc","e":"이미 본 것","t":"다시 새 정보로 주지 않는다",
   "s":"봇마다 본 사건 번호와 본 평점 키를 따로 기억한다 · 번호가 작다고 한꺼번에 버리지 않는다. 정보마다 보이는 순서가 뒤바뀔 수 있기 때문이다",
   "g":[["BotContextFactory",["panicInput","earliestVisibleRating"]],["BotInputLifecycle",["hasSeenEvent"]]]},
  {"k":"out","e":"이번에 처음 본다","t":"전략에 넘긴다","s":"평점은 한 회차에 가장 이른 한 장만 · 밀린 평점은 다음 회차부터 받은 순서대로 한 장씩",
   "g":[["BotContextFactory",["earliestVisibleRating","toVisibleEvent"]],["BotVisibleEvent",[]]]}],

 [{"k":"calc","a":"branch","q":"본 기록은 언제 남나?","e":"공포형","t":"판단이 커밋될 때 남는다",
   "s":"관측은 판단 상태·근거와 같은 트랜잭션에 저장한다 · 커밋된 뒤에야 메모리에도 본 것으로 표시한다 · 판단이 롤백되면 다음 회차에 같은 정보를 다시 본다",
   "g":[["BotDecisionService",["saveObservations"]],["BotInputLifecycle",["markRatingObserved"]]],
   "j":"봇 틱"},
  {"k":"calc","e":"옛 흐름","t":"넘기는 순간 메모리에 남긴다",
   "s":"가격표 없는 옛 시장조성봇 같은 메모리 경로 · 뒤에서 주문이 생략되거나 거절돼도 되돌리지 않는다",
   "g":[["BotContextFactory",["create"]],["BotInputLifecycle",["observeRating","recordEvent"]]]}],

 [{"k":"calc","a":"none","t":"이 걸러내기를 지나지 않는 입력도 있다",
   "s":"모멘텀은 DB의 닫힌 봉과 지난 검사 이후 체결을 읽고, 실적봇 전망은 FT 최종 스탯에서 매 회차 다시 접힌다 · 옛 흐름의 값 이력은 실행마다 한 칸씩 쌓인다 · 셋 다 봇별 지연·추가 대기를 거치지 않는다",
   "g":[["BotContextFactory",["momentumInput"]],["ValueTradingCycleService",["loadForecasts"]],["BotInputLifecycle",["captureReferencePriceHistory"]]]}],

 [{"k":"calc","t":"사건을 쓰는 전략은 공포형뿐이다","s":"모멘텀은 값 흐름만, 시장조성은 순판매량 N과 자기 자산만, 실적은 FT 최종 스탯으로 만든 전망과 실제 최우선 호가만 본다",
   "g":[["PanicStrategy",["evaluate","judge"]]],
   "j":"패닉봇 — 사건과 평점이 겹칠 때"}],
]],

["장애 · 서버가 죽었다 살아날 때", "메모리에 있던 예약과 재시도 목록은 재기동에 사라지고 DB 상태만 남는다. 무엇이 자동으로 이어지고 무엇이 안 이어지는지.", [
 [{"k":"live","t":"켜지면 동기화를 한 번 돌린다","s":"자정을 꺼진 채 넘겼어도 그날 경기가 들어온다",
   "g":[["APIbasedSyncService",["syncUpcomingOnApplicationReady"]]],
   "j":"매일 경기 등록"},
  {"k":"live","t":"SCHEDULED API 경기의 30분 전 예약을 복구한다","s":"DB에서 다시 읽어 전부 잡는다",
   "g":[["FixtureRecheckScheduler",["restoreScheduledTasks"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"}],

 [{"k":"calc","t":"30분 전 시각이 아직 미래","s":"그 시각에 예약한다",
   "g":[["FixtureRecheckScheduler",["schedule"]]]},
  {"k":"calc","t":"30분 전은 지났고 킥오프는 안 지남","s":"기동 직후 바로 실행해 놓친 확인을 메운다",
   "g":[["FixtureRecheckScheduler",["schedule","runPreflight"]]]},
  {"k":"fail","t":"킥오프가 이미 지남 — 예약하지 않는다","s":"사전 확인은 포기한다",
   "r":"라이브 폴링이 그 경기를 집는다. odds가 없으면 FT 분기에서 체인이 한 번 더 시도한다",
   "g":[["FixtureRepository",["findPollingCandidates"]]]}],

 [{"k":"live","t":"폴링이 밀린 상태를 한 번에 처리한다","s":"꺼져 있는 동안 시작했든 끝났든 첫 틱에서 따라잡는다",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures","pollFixture"]]],
   "j":"라이브 폴링"},
  {"k":"calc","t":"SCHEDULED인데 API가 종료 — 바로 종료 처리","s":"같은 FT 순서를 그대로 탄다 · finishedAt은 복구 시각",
   "g":[["Fixture",["finish"]],["EventIngestService",["onFullTime"]]]},
  {"k":"fail","t":"w 없이 꺼졌다 살아난 경기","s":"FT 분기에서 체인을 한 번 돌린다",
   "r":"받으면 FINISHED로 진행. 전원 없음이면 알림 후 FINISHED, 정산 직전에 보류. 예외면 다음 폴링 틱에 다시",
   "g":[["APIbasedSyncService",["fetchAndSnapshotOdds"]],["FeedAdminAlertService",["alert"]]]}],

 [{"k":"fail","t":"안 이어지는 것 — 실패 선수 목록","s":"메모리에만 있어서 재기동에 사라진다",
   "r":"기동 시 동기화 한 번이 전체를 다시 돌아 같은 선수를 다시 실패로 잡는다. 결과는 같아진다",
   "g":[["APIbasedSyncService",["syncUpcomingOnApplicationReady","retryPendingPlayers"]]]},
  {"k":"fail","t":"안 이어지는 것 — 마지막 확인 5분 대기","s":"실패 경기의 다음 시도 시각도 메모리에만 있다",
   "r":"재기동 뒤 첫 1분 틱에 바로 다시 확인한다. 5분이 앞당겨질 뿐이다",
   "g":[["FixtureSettlementScheduler",["tick"]]]},
  {"k":"fail","t":"안 이어지는 것 — 한도 정지 플래그","s":"메모리 플래그라 재기동하면 풀린 것으로 보인다",
   "r":"다시 요청해 보고 한도면 그 응답으로 다시 정지한다. 요청 한 번을 더 쓴다",
   "g":[["APIbasedSyncService",["isRequestLimitPaused","pauseForRequestLimit"]]]}],

 [{"k":"fail","t":"안 이어지는 것 — 봇의 메모리 평점","s":"받은 라이브 평점과 옛 흐름의 관측·값 이력은 사라진다 · 진행 중인 경기라면 다음 폴링부터 다시 쌓인다",
   "r":"공포형이 본 입력·경기별 기억, 모멘텀 상태, 주문 근거, 시장조성봇 가격표, 실적봇 회차는 DB에 있어 그대로 이어진다. PENDING 의도는 다음 봇 회차에 다시 접수한다",
   "g":[["BotInputLifecycle",["initialize","updateRating"]],["BotOrderService",["submitBotSignal"]]],
   "j":"봇 기억 — 언제 생기고 언제 지워지나"}],

 [{"k":"live","t":"매일 00:00이 이 경기를 다시 만나면","s":"등록·갱신 → 상태 반영 · VOID였으면 API가 시작 전·진행 중을 줄 때 되돌아온다",
   "g":[["APIbasedSyncService",["upsertFixture","applyPolledStatus"]],["Fixture",["restoreScheduled"]]]}],
]],



["관리자가 경기·명단을 확정한다", "API가 이적을 늦게 반영하면 실제 출전 명단과 서비스 명단이 어긋난다. 뛰는 선수가 명단에서 빠지고, 심하면 경기가 지워진다. 관리자가 경기와 명단을 잡고 기존 수집으로 되돌리는 길.", [
 [{"k":"nu","t":"어긋난 것을 알아챈다","s":"상장 선수가 뛰는데 명단에 없다 · 홈·원정이 반대로 잡혔다",
   "g":[["FixtureListedPlayerRepository",["findByFixtureIdOrderByPlayerIdAsc"]]]},
  {"k":"calc","t":"급소는 팀 번호 대조 한 줄","s":"선수 행의 팀 번호가 그 경기 홈·원정 번호와 정확히 같아야 명단 행이 생긴다 · 옛 팀이면 어느 쪽도 아니다",
   "g":[["APIbasedSyncService",["rosterEntryFor"]],["Player",["updateCurrentProfile"]]]}],

 [{"k":"nu","a":"branch","q":"그 경기가 이미 등록돼 있나?","e":"있다","t":"경기 번호로 지정한다 — 있으면 그 경기를 쓴다","s":"같은 경기 번호로 두 행을 만들지 않는다",
   "g":[["FixtureRepository",["findByExternalFixtureId"]]]},
  {"k":"nu","e":"없다","t":"없으면 그 번호로 등록한다","s":"대진·대회·팀 번호·킥오프는 API 응답에서 채운다 · API 출처로 저장돼 폴링과 30분 전 예약을 그대로 받는다",
   "g":[["AdminFixtureController",["registerApiFootballFixture"]],["APIbasedSyncService",["registerFixture"]],
        ["ApiFootballFixtureProvider",["fetchByIds","normalizeFixture"]],["FixtureSaveService",["register"]]]}],

 [{"k":"calc","t":"킥오프가 지난 경기도 받는다","s":"예정으로 저장하고 다음 폴링이 실제 상태로 올린다 · 종료·보류·정산 완료 경기만 거부한다",
   "g":[["APIbasedSyncService",["rejectCompletedFixture","validateRegisterRequest"]]]}],

 [{"k":"nu","t":"이 경기의 배당 대상 명단을 확정한다","s":"상장 선수마다 제외·홈·원정을 고른다 · 등록 문으로 보낸 초기 명단도 같은 자리에 확정으로 들어간다",
   "g":[["AdminManualFeedController",["registerFixtureRoster"]],["FixtureRosterService",["registerManual"]],
        ["APIbasedSyncService",["createInitialRoster"]]]},
  {"k":"calc","t":"확정한 홈·원정이 끝까지 쓰인다","s":"결장 행도 이 값으로 홈·원정 w를 고르고 배당도 그 w로 계산된다",
   "g":[["StatIngestService",["ingest"]],["DividendService",["settle"]]]}],

 [{"k":"nu","t":"확정 표시가 경기 행에 남는다","s":"명단 교체와 표시가 한 트랜잭션 · 종료·보류·정산 완료 경기에는 확정할 수 없다",
   "g":[["Fixture",["confirmManualRoster"]],["FixtureRosterService",["registerManual"]]]},
  {"k":"calc","t":"그 뒤로 자동 갱신이 명단을 건드리지 않는다","s":"매일 동기화도 30분 전 재확인도 교체만 건너뛴다 · 상태·이벤트·스탯·odds 수집은 그대로",
   "g":[["APIbasedSyncService",["upsertFixture","recheckFixture"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"},
  {"k":"calc","t":"정리 단계가 그 경기를 지우지도 않는다","s":"확정 경기는 명단 정리 대상에서 통째로 빠진다",
   "g":[["APIbasedSyncService",["updateScheduledFixtureRosters"]]],
   "j":"매일 경기 등록"}],

 [{"k":"calc","a":"branch","q":"지금 그 경기는 어느 시점인가?","e":"시작 전","t":"시작 전이면 — 30분 전 확인부터","s":"예약이 잡히고 소속 재확인과 odds를 거쳐 정상 폴링으로 · 상태는 다음 폴링이 정한다",
   "g":[["FixtureRecheckScheduler",["reschedule","schedule"]]],
   "j":"경기 전 확인 — 킥오프 30분 전"},
  {"k":"calc","e":"진행 중","t":"진행 중이면 — 다음 틱이 LIVE로 올린다","s":"그 시점까지 API가 주는 이벤트를 받고 평점을 갱신한 뒤 계속 폴링",
   "g":[["LiveEventPollingScheduler",["pollFixture","pollStats"]],["Fixture",["markLive"]],
        ["BotInputLifecycle",["updateRating"]]],
   "j":"라이브 폴링"},
  {"k":"calc","e":"이미 끝남","t":"이미 끝났으면 — 다음 틱이 FT 순서를 탄다","s":"종료 스탯·이벤트를 저장하고 종료 처리 · 여기서 바로 지급하지 않는다",
   "g":[["LiveEventPollingScheduler",["pollFixture"]],["StatIngestService",["ingest"]],
        ["EventIngestService",["onFullTime"]]],
   "j":"라이브 폴링"}],

 [{"k":"calc","a":"back","t":"어느 갈래든 유예 하루 뒤 마지막 확인 → 지급","s":"FT 뒤에 등록해도 유예를 건너뛰지 않는다",
   "g":[["FixtureSettlementService",["findDueFixtureIds","finalCheck"]],["DividendService",["settle"]]],
   "j":"경기 종료 → 배당"},
  {"k":"nu","t":"odds가 없으면 비상문으로 넣는다","s":"킥오프 뒤에도 받는다 · VOID가 된 경기는 같은 문에서 예정으로 돌아온다",
   "g":[["AdminManualFeedController",["snapshotOdds"]],["FixtureSaveService",["snapshotOddsAndRestoreVoid"]]],
   "j":"odds 스냅샷 → 난이도 w"}],
]],


["종료 뒤 누락 선수 보완", "경기가 끝났는데 한 선수만 배당을 못 받았을 때. 명단 · 스탯 · 지급 준비 · 지급 기록 중 무엇이 없는지 나눠 보고, 경기 상태에 맞는 자리로 넣는다.", [
 [{"k":"nu","t":"네 가지를 순서대로 본다","s":"명단 행 · 스탯 행 · FT 시점 보유 수량 · 지급 기록",
   "g":[["FixtureListedPlayerRepository",["findByFixtureIdOrderByPlayerIdAsc"]],
        ["PlayerMatchStatRepository",["findByFixtureIdAndPlayerId"]],
        ["DividendEntitlementRepository",["findByFixtureIdAndPlayerId"]],
        ["DividendPayoutRepository",["existsByFixtureIdAndPlayerId"]]]}],

 [{"k":"calc","t":"명단 있음 · 스탯 없음 — 누락이 아니다","s":"결장 0점 행이 만들어져 0원으로 지급된 것 · 수기 스탯을 넣을 일이 아니다",
   "g":[["StatIngestService",["ingest"]]]},
  {"k":"calc","t":"명단·스탯 있음 · 지급 기록 없음 — 아직 정산 전이다","s":"유예 중이거나 마지막 확인이 실패해 밀린 것 · 손댈 것이 없다",
   "g":[["FixtureSettlementService",["findDueFixtureIds"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"nu","t":"명단 없음 — 그 선수만 넣는 문이 있다","s":"경기를 다시 종료 처리하지 않는다 · 관리자가 홈·원정을 지정하고, 이미 지급된 선수면 그냥 돌아간다",
   "g":[["AdminFixtureController",["supplementPlayer"]],["FixtureSettlementService",["supplementPlayer"]],
        ["DividendService",["isPlayerSettled"]]]},
  {"k":"fail","t":"저장된 스탯이 없으면 거부한다","s":"명단만 넣고 지급 준비·지급으로 넘어가지 않는다",
   "r":"수기 스탯 입력으로 그 경기 스탯을 채운 뒤 다시 부른다",
   "g":[["FixtureSettlementService",["supplementPlayer"]],
        ["PlayerMatchStatRepository",["findByFixtureIdAndPlayerId"]],
        ["AdminManualFeedController",["submitFixtureStats"]]]}],

 [{"k":"calc","t":"지급 준비는 있으면 그대로, 없을 때만 만든다","s":"기존 대상 수량은 다시 계산하지 않는다 · 없으면 부르는 순간의 보유량을 FT 수량으로 삼는다",
   "g":[["DividendService",["onFullTime"]],
        ["DividendEntitlementRepository",["findByFixtureIdAndPlayerId"]],
        ["HoldingRepository",["findHoldersForDividendSnapshot"]]]}],

 [{"k":"calc","t":"경기가 아직 종료 상태면 정산이 알아서 집는다","s":"다음 1분 틱에 명단 전원을 다시 돈다 · 이미 지급된 선수는 건너뛴다",
   "g":[["FixtureSettlementService",["settleFixture"]],["DividendPayoutRepository",["existsByFixtureIdAndPlayerId"]]],
   "j":"경기 종료 → 배당"},
  {"k":"calc","t":"이미 정산 완료면 그 선수만 지급한다","s":"경기는 SETTLED 그대로 · 중복 지급은 지급 기록 유일 제약이 막는다",
   "g":[["FixtureSettlementService",["supplementPlayer"]],["DividendService",["settle","isPlayerSettled"]]]}],

 [{"k":"calc","a":"back","t":"자동 작업과 겹쳐도 안전한 것","s":"정리 단계는 예정 경기만 보므로 종료된 경기의 보완 명단은 덮이지 않는다 · 이미 지급된 선수는 지급 기록이 있어 건너뛴다 · 같은 요청을 두 번 보내도 두 번 지급되지 않는다",
   "g":[["APIbasedSyncService",["updateScheduledFixtureRosters"]],
        ["DividendPayoutRepository",["existsByFixtureIdAndPlayerId"]],["DividendService",["settle"]]]}],
]],


["주가 — 체결 → 봉 → 차트·실시간", "Player에 가격 칸은 없다. 현재가 = 최근 체결가, 전일 종가 = 확정 일봉. 체결이 커밋되면 메모리 봉과 DB 봉 두 길로 간다.", [
 [{"k":"live","t":"체결이 난다","s":"주문 트랜잭션 안에서 TradeExecutedEvent를 낸다",
   "g":[["MatchingEngine",["match"]]]}],

 [{"k":"calc","t":"커밋된 체결만 메모리 1분봉에 넣는다","s":"AFTER_COMMIT · 롤백된 체결은 화면 봉에 안 남는다",
   "g":[["AfterCommitTradeEventListener",["handle"]],["LiveCandleAggregator",["aggregate"]]]},
  {"k":"out","t":"선수마다 현재 봉 + 닫힌 봉 3개만 보관","s":"다섯 번째가 생기면 제일 오래된 봉을 버린다",
   "g":[["LiveCandleAggregator",["add","getSnapshots"]]]}],

 [{"k":"out","t":"1초마다 바뀐 봉만 WebSocket으로 보낸다","s":"/topic/players/{id} · version이 바뀐 봉만",
   "g":[["LiveCandlePublisher",["publishChangedCandles"]]]}],

 [{"k":"live","t":"매분 UTC 정각 — 체결을 접어 확정 봉을 만든다","s":"1분 → 15분 → 1시간 → 1일 → 1주로 말아 올린다 · UPSERT",
   "g":[["CandleAggregator",["aggregateRecentBuckets","aggregateRecentMinuteBuckets","rollUpRecentBuckets"]],["PriceCandleRepository",["upsert"]]]},
  {"k":"live","t":"자정 — 보관 정책 · 첫 실행 — 백필","s":"오래된 봉 삭제 · 캔들 테이블이 비었으면 최근 체결로 채운다",
   "g":[["CandleAggregator",["purgeExpiredCandles","backfillRecentBuckets"]],["PriceCandleRepository",["deleteOlderThan"]]]}],

 [{"k":"calc","t":"차트 응답 = DB 확정 봉 + 메모리 봉","s":"선수 · 봉 굵기 · 기간",
   "g":[["MarketQueryController",["getChartInfo"]],["ChartQueryService",["getChart"]]]},
  {"k":"calc","t":"현재가·전일 종가는 그때그때 계산","s":"최근 체결가 없으면 상장가 · 확정 일봉 없으면 상장가",
   "g":[["PlayerService",["getPlayer","latestDailyCloseMap"]],["TradeRepository",["findLatestByPlayerIdIn"]],
        ["PriceCandleRepository",["findLatestDailyCloseByPlayerIdIn"]]]},
  {"k":"calc","t":"목록용 미니 그래프","s":"선수마다 최대 12점 · 확정 일봉 종가(오래된 순) + 맨 오른쪽 현재가 · 일봉이 모자라면 맨 왼쪽에 상장가",
   "g":[["MarketQueryController",["getSparklines"]],["ChartQueryService",["getSparklines"]],
        ["PriceCandleRepository",["findRecentDailyCloseByPlayerIdIn"]]]}],
]],

["총자산 → 일별 스냅샷 → 리더보드", "지갑 + 보유 × 최근 체결가, 예약분 포함. UTC 자정에 회원별 한 줄씩 남기고, 리더보드는 전날 마감과 지금을 비교한다 (D18).", [
 [{"k":"live","t":"UTC 00:00에 깨어난다","s":"직전 날짜의 회원별 총자산",
   "g":[["DailyAssetSnapshotService",["snapshotPreviousDay"]]]}],

 [{"k":"calc","t":"회원별 총자산을 계산한다","s":"지갑 + 예약 현금 + 보유(예약 포함) × 최근 체결가",
   "g":[["PortfolioValuationService",["totalAssetUnit"]],["TradeRepository",["findLatestByPlayerIdIn"]]]}],

 [{"k":"out","t":"전날 마감 값으로 한 줄 저장","s":"member_daily_asset_snapshot",
   "g":[["MemberDailyAssetSnapshotRepository",["save"]]]}],

 [{"k":"calc","t":"리더보드 — 전날 마감 vs 지금","s":"시장조성 봇·관리자 제외 · 전날 값 없는 회원 제외 · 배당 순위는 DIVIDEND 거래 합",
   "g":[["LeaderboardController",["getReturnLeaderboard","getDividendLeaderboard","getMyRanking"]],["LeaderboardService",["getLeaderboard","getMyRanking"]]]},
  {"k":"calc","t":"내 자산 추이 — 1주·1개월·전체","s":"저장된 스냅샷을 그대로 읽는다",
   "g":[["WalletController",["getMyAssetHistory"]],["WalletService",["getAssetHistory"]]]},
  {"k":"calc","t":"보유 평가 · 오늘 경기 보유 종목","s":"종목별 평가금액·손익 합계",
   "g":[["HoldingController",["getMyPortfolio","getTodayHoldingFixtures"]],["HoldingQueryService",["getMyPortfolio","getTodayHoldingFixtures"]]]}],
]],

["정산 결과·뉴스 → 봇 기대치 E[s]", "봇은 선수 기대 점수를 상장 기준선에서 시작해 정산된 경기마다 EWMA로 옮기고, 뉴스는 계수로 곱한다. 봇 틱마다 다시 접는다. 지금 실적봇의 주문 판단은 이 값이 아니라 FT 최종 스탯으로 만든 전망 F를 쓴다.", [
 [{"k":"live","t":"봇 틱이 선수 묶음의 이력을 읽는다","s":"실적봇만 선수·반영률 α 조합으로 묶는다 · DB 조회 두 번을 먼저 끝내고 조합별 계산만 병렬로 · 틱마다 처음부터 접고 저장하지 않는다",
   "g":[["BotContextFactory",["loadTickSnapshot","expectationInputMap","loadEsRelativeMilliMap"]]]}],

 [{"k":"ext","t":"정산된 경기의 점수 S","s":"settledAt ≤ now인 경기만 · 시각 순",
   "g":[["DividendPayoutRepository",["findSettledExpectationHistoryByPlayerIdIn"]]]},
  {"k":"ext","t":"부상·징계·복귀 뉴스","s":"supersede 말단만 · 정정된 뉴스는 안 들어간다",
   "g":[["PlayerMatchEventRepository",["findActiveExpectationNewsHistoryByPlayerIdIn"]]]}],

 [{"k":"calc","t":"경기마다 관측값을 내고 EWMA로 옮긴다","s":"alphaBp만큼 이동 · 경기와 뉴스를 시각 순으로 접는다",
   "g":[["BotExpectationCalculator",["calculateRelativeExpectationMilli","observedSMilli","updateEsMilli"]]]},
  {"k":"calc","t":"뉴스 계수를 곱한다","s":"INJURY 0.9 · SUSPENSION 0.95 · RETURN 1.05 (bot_config)",
   "g":[["BotExpectationCalculator",["applyNewsFactorMilli"]],["BotContextFactory",["readNewsFactorMilli"]]]}],

 [{"k":"calc","t":"뉴스는 그 뒤 첫 경기가 정산되면 효력이 끝난다","s":"부상 소식 뒤 한 경기를 치르면 그 경기 성적이 답이므로 계수를 더 곱하지 않는다 · 마지막 정산 경기 뒤의 뉴스만 곱한다",
   "g":[["BotExpectationCalculator",["calculateRelativeExpectationMilli","applyNewsFactorMilli"]]]},
  {"k":"calc","t":"접는 도중 하한을 지킨다","s":"0.2 밑으로는 내려가지 않는다 · 연속 악재로 기대치가 0에 붙는 것을 막는다",
   "g":[["BotExpectationCalculator",["calculateRelativeExpectationMilli"]]]}],

 [{"k":"calc","a":"none","t":"기대치는 상장 기준을 1.0으로 둔 상대값이다","s":"선수의 원래 기대 점수가 아니라 '상장 때 기대보다 몇 배인가'다 · 1.2면 상장 때보다 20% 잘하고 있다는 뜻",
   "g":[["BotExpectationCalculator",["observedSMilli"]]]},
  {"k":"calc","t":"매 회차 이력을 처음부터 다시 접는다","s":"같은 경기 영향을 회차마다 또 더하는 것이 아니다 · 저장해 두는 값도 없다",
   "g":[["BotContextFactory",["loadEsRelativeMilliMap","esRelativeMilli"]]]}],

 [{"k":"out","t":"실적봇 컨텍스트에 실린다","s":"적정값 = 상장가 × 기대치를 계산하는 옛 판단(evaluate) 입력",
   "g":[["BotContextFactory",["esRelativeMilli","create"]],["ValueInvestorStrategy",["evaluate"]],["FairValueCalculator",["fairPricePt"]]]},
  {"k":"calc","t":"지금은 주문 판단에 쓰이지 않는다","s":"실적봇은 전부 전망이 있어 회차 흐름을 타므로 옛 판단(evaluate)을 부르지 않는다 · 계산 자체는 매 틱 돈다",
   "g":[["ValueInvestorStrategy",["managesOrders"]],["BotEngine",["tick"]]],
   "j":"실적봇 — 전망과 매매 회차"}],
]],

["리플레이 재생", "관리자 개발·데모 도구. 파일 한 장에 경기·odds·명단·이벤트·평점·최종 스탯이 다 있다. 파일은 올릴 때 DB에 보관하고, 1초 틱으로 경기 분을 따라간다.", [
 [{"k":"nu","t":"올리기 — 경기 JSON을 보관한다","s":"이름 = 외부 경기 번호.json · 파일에 odds가 없으면 함께 받은 수기 1X2 odds를 합친다 · 같은 경기를 다른 내용으로 다시 올리면 거절",
   "g":[["AdminReplayController",["uploadFixtureFile"]],["ReplayFixtureFileService",["upload"]],["ReplayFixtureFileRepository",["findByFileName"]]]},
  {"k":"calc","t":"API-Football 원본 응답이면 내부 형식으로 옮긴다","s":"자책골·실축 PK는 버린다 · 도움은 따로 한 건 · 교체는 나간 선수·들어온 선수로 나눈다 · 최종 스탯을 종료 분 평점 한 장으로도 복사",
   "g":[["ReplayFixtureFileNormalizer",["normalize"]]]},
  {"k":"nu","t":"보관한 파일 목록을 본다","s":"최근 업로드 순 · 대회·팀·이벤트 수·odds 유무",
   "g":[["AdminReplayController",["getFiles"]],["ReplayFixtureFileService",["getFiles"]]]}],

 [{"k":"nu","t":"준비 — 보관한 파일에서 경기를 등록한다","s":"경기 · odds · 명단 · odds 블록 없으면 거부",
   "g":[["AdminReplayController",["prepare"]],["ReplayBasedSyncService",["prepareFromFixtureFile"]],["ReplayFixtureFileReader",["read"]]]}],

 [{"k":"nu","t":"시작 — 배속을 정한다","s":"이벤트 큐와 평점 큐를 만든다",
   "g":[["AdminReplayController",["start"]],["ReplayProvider",["start"]],["ReplayMatchStatProvider",["readFromFixtureFile","readRatingSnapshotList"]]]}],

 [{"k":"live","t":"1초마다 — 때가 된 것을 쏜다","s":"같은 분이면 평점 먼저, 이벤트 다음 · 뉴스는 시작과 동시에",
   "g":[["ReplayProvider",["tick","isDue"]]]}],

 [{"k":"calc","t":"평점 → 봇 메모리","s":"경기 분에 맞춰 인메모리 평점 맵",
   "g":[["BotInputLifecycle",["updateRating"]]]},
  {"k":"calc","t":"이벤트 → 저장","s":"API·수기와 같은 저장 경로",
   "g":[["EventIngestService",["ingest"]]]}],

 [{"k":"out","t":"두 큐가 다 비면 FT","s":"최종 스탯 저장 → 보유 스냅샷 → 평점 정리 대기(최소 5분, 대상 공포형 봇이 모두 본 뒤 지움)",
   "g":[["StatIngestService",["ingest"]],["EventIngestService",["onFullTime"]],["BotInputLifecycle",["markFixtureClosing"]]]},
  {"k":"nu","t":"정지","s":"진행 중인 재생을 멈춘다",
   "g":[["AdminReplayController",["stop"]],["ReplayProvider",["stop"]]]},
  {"k":"nu","t":"진행 상태를 본다","s":"재생 중 여부 · 배속 · 지난 경기 분 · 처리한 이벤트 수 / 전체",
   "g":[["AdminReplayController",["getStatus"]],["ReplayProvider",["getStatus"]]]}],
]],

["수기 입력 — 게임마스터", "관리자가 REST로 직접 넣는 여섯 개의 문. 서로를 부르지 않는 독립 입력이다. 저장 경로만 API·리플레이와 같다.", [
 [{"k":"nu","t":"경기 등록","s":"odds가 같이 와야 한다 · 없으면 거부",
   "g":[["AdminFixtureController",["registerManualFixture"]],["ManualSyncService",["registerFixture"]],
        ["FixtureSaveService",["register"]]]},
  {"k":"nu","t":"배당 대상 명단","s":"명단 행만 넣는다 · 스탯을 만들지 않는다",
   "g":[["AdminManualFeedController",["registerFixtureRoster"]],["FixtureRosterService",["register"]]]}],

 [{"k":"nu","a":"none","t":"이벤트 한 건","s":"골 · 도움 · VAR …",
   "g":[["AdminManualFeedController",["submitFixtureEvent"]],["ManualProvider",["submitEvent"]],
        ["EventIngestService",["ingest"]]]},
  {"k":"nu","t":"선수 뉴스 한 건","s":"경기 없는 이벤트 · 부상 · 징계 · 복귀",
   "g":[["AdminManualFeedController",["submitPlayerNews"]],["ManualProvider",["submitNews"]]]}],

 [{"k":"nu","a":"none","t":"배당률 비상 입력","s":"30분 전에 못 받은 API 경기용 · 명단·스탯과 무관하다",
   "g":[["AdminManualFeedController",["snapshotOdds"]],["FixtureSaveService",["snapshotOdds"]]],
   "j":"odds 스냅샷 → 난이도 w"},
  {"k":"nu","t":"스탯·평점 스냅샷","s":"봇 평점 메모리 + player_match_stat · 명단을 고치지 않는다",
   "g":[["AdminManualFeedController",["submitFixtureStats"]],["ManualMatchStatProvider",["submitStats"]],
        ["StatIngestService",["ingest"]]]}],

 [{"k":"out","a":"none","t":"FT 선언","s":"보유 스냅샷을 만들고 마지막 평점을 정리 대기로 둔다(최소 5분, 대상 공포형 봇이 모두 본 뒤 지움)",
   "g":[["AdminManualFeedController",["finishFixture"]],["EventIngestService",["onFullTime"]],
        ["ManualMatchStatProvider",["markFixtureClosing"]]]},
  {"k":"fail","t":"명단을 넣어도 스탯이 생기지 않는다","s":"명단 문과 스탯 문은 서로를 부르지 않는다",
   "r":"스탯이 필요하면 스탯 문으로 따로 넣는다. 반대로 스탯만 넣고 명단이 비어 있으면 FT 선언에서 보유 스냅샷이 만들어지지 않는다",
   "g":[["FixtureRosterService",["register"]],["StatIngestService",["ingest"]]]}],
]],


["주문 정정·취소", "정정은 취소 + 새 주문이다. 남은 수량만큼 잠근 돈·주식을 풀어 준다. 취소가 끝나면 같은 선수 락 안에서 시장조성봇 호가를 다시 맞춘다. 유저 취소는 이벤트(OrderBookChanged)로, 봇 쪽 취소는 부른 서비스가 직접 맞춘다.", [
 [{"k":"nu","t":"유저가 정정·취소한다","s":"PATCH · DELETE · 알림 켬",
   "g":[["OrderController",["modifyOrder","cancelOrder"]]]}],

 [{"k":"calc","t":"주문의 종목을 찾아 종목 행 → 주문 행 순으로 잠근다","s":"체결과 같은 락 순서라 매칭 중인 주문과 겹치지 않는다",
   "g":[["OrderRepository",["findPlayerIdByOrderId","findWithLockById"]],["PlayerRepository",["findWithLockById"]]]}],

 [{"k":"calc","t":"내 주문인지 확인한다","s":"남의 주문이면 있는지조차 드러내지 않고 '없음'으로 거절",
   "g":[["OrderService",["modifyOrder","cancelOrder","verifyOrderOwner"]]]}],

 [{"k":"out","t":"남은 수량의 예약을 푼다","s":"매수는 접수 때 잡은 예약에서 체결마다 쓴 몫을 뺀 실제 잔액 · 매도는 남은 주식",
   "g":[["OrderExecutor",["cancel","remainingBuyReservationUnit"]],["Order",["cancel"]],
        ["Wallet",["releaseReserved"]],["Holding",["releaseReserved"]]]}],

 [{"k":"calc","a":"branch","q":"무엇을 요청했나?","e":"취소","t":"시장조성봇 호가를 다시 맞춘다","s":"OrderBookChanged 이벤트 · 빠진 호가 자리를 같은 락·같은 트랜잭션 안에서 반영한다",
   "g":[["BotOrderService",["onOrderBookChanged","manageMarketMakerOrders"]],["MarketMakerStrategy",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"},
  {"k":"out","e":"정정","t":"새 주문으로 다시 접수한다","s":"주문 접수 → 체결과 같은 문 · 새 주문 접수가 실패하면 취소도 함께 되돌린다",
   "g":[["OrderService",["placeOrder"]]],
   "j":"주문 접수 → 체결"}],

 [{"k":"live","a":"none","t":"봇 주문을 거두는 문은 따로 셋이다","s":"셋 다 알림을 끄고(SUPPRESS) 같은 락 순서를 지킨다 · 여러 건은 회원 번호 순으로 잠가 예약을 회원마다 한 번에 푼다",
   "g":[["OrderService",["cancelOrder","cancelActiveOrders","cancelOrders"],"ind"]]}],

 [{"k":"live","t":"한 건씩 — 정합화·회차·청소가 직접 거둔다","s":"시장조성봇 정합화의 남는 호가 · 실적봇 회차·고아 주문 · 만료된 미관리 봇 주문 · 부른 쪽이 앞뒤 정합화를 직접 한다",
   "g":[["MarketMakerOrderManager",["manageOrders"]],["ValueTradingCycleService",["cancelOrders","cancelOrphanOrders"]],
        ["BotOrderService",["cancelExpiredBotOrders"]],["OrderService",["cancelOrder"]]]},
  {"k":"live","t":"고른 여러 건 — 모멘텀·공포형 판단이 근거를 잃은 주문","s":"판단 트랜잭션 안에서 새 근거 저장보다 먼저 취소한다",
   "g":[["BotOrderService",["applyBotDecision"]],["OrderService",["cancelOrders"]]],
   "j":"봇 틱"},
  {"k":"live","t":"봇·종목 단위 — OFF·은퇴·옛 흐름","s":"그 봇의 활성 주문을 한 트랜잭션에 모두 취소 · 걸려 있던 근거는 무효로 끝낸다 · 끝나면 시장조성봇 호가를 맞춘다",
   "g":[["BotEngine",["tick"]],["BotOrderService",["cancelActiveOrders"]],["OrderService",["cancelActiveOrders"]],["BotOrderSignal",["invalidate"]]]},
  {"k":"live","t":"종목 단위 — 관리자가 봇 강도를 바꿀 때","s":"가격표가 있는 시장조성봇 호가는 빼고 거둔다 · 끝나면 정합화가 OFF면 시장조성봇 주문도 거두고 LOW면 유지한다",
   "g":[["ListingService",["changeBotIntensity"]],["BotOrderService",["cancelActiveBotOrders"]],
        ["MarketMakerStrategy",["findMarketMakerId","manageOrders"]],["OrderService",["cancelOrders"]]]}],
]],

["저자산 충전 보너스", "총자산이 기준선 아래로 떨어진 사람에게 충전해 준다. 봇은 거부한다 (D42). 지급 본문은 아직 TODO 6단계다.", [
 [{"k":"nu","t":"유저가 보너스를 요청한다","s":"기준선 조회도 같은 컨트롤러",
   "g":[["WalletController",["claimDailyBonus","getDailyBonusThreshold"]]]}],

 [{"k":"calc","t":"기준선을 읽는다","s":"daily_bonus_threshold_pt",
   "g":[["MarketConfigService",["getDailyBonusThresholdPt"]]]}],

 [{"k":"calc","t":"자격을 본다 — 아직 TODO","s":"BOT이면 거부 → 총자산 < 기준선 · 지금은 예외만 던진다",
   "g":[["WalletService",["claimDailyBonus"]]]}],

 [{"k":"out","t":"거래 기록으로 지급 (예정)","s":"reason = DAILY_BONUS",
   "g":[["AccountTransactionService",["record"]]]}],
]],

["회원가입·로그인·요청 인증", "가입 때 지갑과 초기 자산, 기본 관심 폴더를 같이 만든다. 이후 모든 요청은 JWT 필터를 지난다.", [
 [{"k":"nu","t":"가입","s":"이메일 · 비밀번호는 BCrypt",
   "g":[["AuthController",["signup"]],["AuthService",["signup"]]]}],

 [{"k":"out","t":"빈 지갑 + 기본 관심 폴더","s":"한 트랜잭션",
   "g":[["Wallet",["createEmpty"]],["WatchlistFolderRepository",["save"]]]},
  {"k":"out","t":"초기 자산은 거래 기록으로","s":"SEED · BONUS_POOL → USER (§4.3)",
   "g":[["AccountTransactionService",["record"]]]}],

 [{"k":"nu","t":"로그인 · 재발급","s":"일반 회원 Access+Refresh · 관리자 Access만",
   "g":[["AuthController",["login","refresh"]],["AuthService",["login","refresh"]],["JwtTokenProvider",["createAccessToken","createRefreshToken"]]]}],

 [{"k":"live","t":"모든 요청 — 토큰 검사","s":"서명·만료 · memberId·role 추출",
   "g":[["JwtAuthFilter",["doFilterInternal"]],["JwtTokenProvider",["validateAccessToken","getMemberId","getRole"]]]}],

 [{"k":"nu","t":"내 정보 · 비밀번호 · 프로필 이미지","s":"JPEG·PNG만",
   "g":[["AuthController",["getMyInfo","changePassword","uploadProfileImage"]],["AuthService",["changePassword"]],["ProfileImageService",["upload"]]]}],
]],

["정산 보류·해제", "종료된 경기의 자동 정산을 멈추고 다시 푼다. 보류하면 정산 대상 조회에서 빠지고, 풀면 그 자리로 돌아온다. 영구히 지급하지 않기로 하면 배당 취소로 닫는다.", [
 [{"k":"nu","t":"관리자가 보류한다","s":"FINISHED 경기만 · 다른 상태면 거부한다",
   "g":[["AdminFixtureController",["holdSettlement"]],["FixtureSettlementService",["holdSettlement"]]]},
  {"k":"calc","t":"odds 없이 유예가 끝나면 알아서 보류된다","s":"정산 직전 확인이 odds를 보고 보류로 보낸다 · 관리자에게 알린다",
   "g":[["FixtureSettlementService",["finalCheck","holdFixtureWithoutOdds"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"out","t":"FINISHED → SETTLEMENT_HELD","s":"finishedAt은 그대로 둔다",
   "g":[["Fixture",["holdSettlement"]]]}],

 [{"k":"calc","t":"정산 대상 조회에서 빠진다","s":"1분 틱이 FINISHED만 고르기 때문 · 유예가 지나도 돌지 않는다",
   "g":[["FixtureSettlementService",["findDueFixtureIds"]],["FixtureRepository",["findByStatusAndFinishedAtBefore"]]],
   "j":"경기 종료 → 배당"},
  {"k":"calc","t":"폴링도 상태를 건드리지 않는다","s":"보류·정산 완료 경기는 상태 반영에서 그냥 넘어간다",
   "g":[["APIbasedSyncService",["applyPolledStatus"]]]}],

 [{"k":"nu","t":"해제한다","s":"SETTLEMENT_HELD에서만 · 다른 상태면 거부한다",
   "g":[["AdminFixtureController",["releaseSettlementHold"]],["FixtureSettlementService",["releaseSettlementHold"]]]}],

 [{"k":"out","t":"SETTLEMENT_HELD → FINISHED","s":"종료 시각을 그대로 둔다 · 유예를 다시 세지 않는다",
   "g":[["Fixture",["releaseSettlementHold"]]]}],

 [{"k":"calc","a":"branch","q":"푼 시점에 유예 하루가 지났나?","e":"지났다","t":"다음 1분 틱이 바로 집는다",
   "s":"보류를 오래 끌었거나 종료가 하루 넘은 경기",
   "g":[["FixtureSettlementService",["findDueFixtureIds"]]]},
  {"k":"calc","e":"아직 남았다","t":"남은 시간만큼 더 기다린다","s":"종료 직후에 묶었다가 금방 풀면 여기에 해당한다",
   "g":[["FixtureRepository",["findByStatusAndFinishedAtBefore"]]]}],

 [{"k":"calc","t":"다음 1분 틱의 마지막 확인부터 다시 탄다","s":"보류 전에 서 있던 자리로 돌아온다 · odds를 넣지 않고 풀었으면 거기서 다시 보류된다",
   "g":[["FixtureSettlementScheduler",["tick"]],["FixtureSettlementService",["finalCheck"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"nu","a":"none","t":"배당 취소 — 보류한 경기를 영구히 지급하지 않는다","s":"SETTLEMENT_HELD에서만 · 관리자가 누를 HTTP 문은 아직 열지 않았다",
   "g":[["FixtureSettlementService",["cancelSettlement"]]]}],

 [{"k":"out","t":"SETTLEMENT_HELD → SETTLEMENT_CANCELED","s":"되돌리지 않는 끝 상태",
   "g":[["Fixture",["cancelSettlement"]]]}],

 [{"k":"calc","t":"어느 경로도 이 경기를 다시 열지 않는다","s":"해제·정산 대상 조회·FT 신호·매일 동기화·명단 확정·누락 선수 보완이 모두 거부하거나 건너뛴다",
   "g":[["Fixture",["releaseSettlementHold","finish","markVoid"],"ind"],["EventIngestService",["onFullTime"]],
        ["APIbasedSyncService",["applyPolledStatus","upsertFixture","rejectCompletedFixture"],"ind"],
        ["FixtureRosterService",["registerManual"]],["FixtureSettlementService",["supplementPlayer"]]]}],
]],


["거래 기록 무결성 검증", "관리자 데모. 거래 기록을 처음부터 다시 재생해 지금 잔액·보유량과 맞는지 본다 (D14).", [
 [{"k":"nu","t":"관리자가 검증을 요청한다","s":"GET 한 번",
   "g":[["AdminIntegrityController",["verify"]]]}],

 [{"k":"calc","t":"거래 기록을 처음부터 재생한다","s":"회원별 현금 · 보유별 주식을 누적",
   "g":[["TransactionReplayVerifier",["verify"]],["AccountTransactionRepository",["findAll"]]]}],

 [{"k":"calc","t":"지갑과 대조","s":"현금",
   "g":[["TransactionReplayVerifier",["compareWallets"]],["WalletRepository",["findAll"]]]},
  {"k":"calc","t":"보유와 대조","s":"주식",
   "g":[["TransactionReplayVerifier",["compareHoldings"]],["HoldingRepository",["findAll"]]]}],

 [{"k":"out","t":"보고서 — 불일치 목록 + 통화량","s":"유통량 · 누적 발행 · 누적 소각",
   "g":[["TransactionReplayVerifier",["verify"]]]}],
]],

["상장 전 준비 데이터", "다루는 대회는 CSV 두 장으로 정한다. 리그 CSV가 대회 거래 기록·분류·리그 강도를, 컵 CSV가 컵·대륙 대회의 거래 기록·분류를 채운다. 선수별 봇 강도도 여기서 바꾼다.", [
 [{"k":"nu","t":"리그 CSV 업로드","s":"POST /imports/leagues — 이 파일에 있는 리그만 다룬다",
   "g":[["AdminPlayerController",["importLeagues"]],["LeagueCatalogImporter",["importCatalog","readLeagueData"]]]}],

 [{"k":"out","t":"대회 거래 기록·분류 맞추기","s":"CSV에만 있으면 추가 · 둘 다 있으면 바뀐 값만 갱신 · DB에만 있으면 삭제",
   "g":[["CompetitionCatalogSync",["sync"]]]}],

 [{"k":"calc","t":"거래 기록 확인","s":"CSV의 대회가 competition에 다 들어갔는지 — 없으면 실패",
   "g":[["LeagueCatalogImporter",["validateCompetitionCatalog"]]]}],

 [{"k":"calc","t":"리그 강도 환산율","s":"c = clamp(0.5^(scoreGap/13), 0.2, 1.0) — 기준은 그 파일의 최고 Opta 점수 (D41)",
   "g":[["LeagueStrengthCalculator",["domesticLeagueMultiplierMilli"]]]}],

 [{"k":"out","t":"리그 강도 스냅샷 저장","s":"업로드 날짜가 묶음 · 같은 날짜에 값이 다르면 실패",
   "g":[["LeagueCatalogImporter",["validateExistingSnapshotSet"]],["LeagueStrengthSnapshotRepository",["saveAll"]]]}],

 [{"k":"nu","t":"컵 CSV 업로드","s":"POST /imports/cups — 파일에 적힌 competition_type 그대로 분류한다",
   "g":[["AdminPlayerController",["importCups"]],["CupCatalogImporter",["importCatalog","toCatalogEntry"]],["CompetitionCatalogSync",["sync"]]]}],

 [{"k":"nu","t":"선수 봇 강도 변경","s":"OFF · LOW · HIGH → 봇 틱 P0가 읽는다",
   "g":[["AdminPlayerController",["changeBotIntensity"]],["ListingService",["changeBotIntensity"]],["Player",["changeBotIntensity"]],["BotEngine",["tick"]]]}],
]],

["알림", "조회·읽음·삭제만 있다. 사건이 알림을 만드는 경로는 아직 없다 (§8).", [
 [{"k":"nu","t":"내 알림 조회 · 안 읽은 수","s":"최신순",
   "g":[["NotificationController",["getMyNotifications","getUnreadCount"]],["NotificationService",["getNotifications","getUnreadCount"]]]}],

 [{"k":"calc","t":"소유권 확인 후 읽음·삭제","s":"남의 알림이면 거부",
   "g":[["NotificationController",["read","delete","deleteAll"]],["NotificationService",["read","delete","deleteAll"]],["NotificationRepository",["findByIdAndMemberId"]]]}],

 [{"k":"out","t":"알림을 만드는 곳 — 아직 없음","s":"체결 · FT · 배당 · 선수 상태 변경에서 만들 예정 (§8 [ ])",
   "g":[["NotificationRepository",["save"]]]}],
]],

["시장이 한 바퀴 도는 길", "상장에서 시작해 주문·체결·배당을 지나 다시 주문 판단으로 돌아온다. 상자들은 서로를 직접 부르지 않는다 — 각자 다른 시각에 도는 독립 작업이고, 앞 단계가 남긴 값을 뒤 단계가 읽을 뿐이다. 각 상자의 → 링크로 그 단계의 상세 흐름에 들어간다.", [
 [{"k":"nu","t":"① 선수를 종목으로 연다","s":"상장가 · 총 주식 수 · 주당 배당 단위가 여기서 영구 동결된다",
   "g":[["ListingService",["listPlayer"]]],
   "j":"선수 상장"}],

 [{"k":"out","t":"② 봇 계정·전략 설정·초기 현금·주식을 배정한다","s":"상장과 같은 트랜잭션 · 시장조성봇은 30% 기준량의 절반, 방향성 봇은 예산의 최대 절반을 주식으로 받는다 · 시장조성봇 가격표를 상장가로 고정한다",
   "g":[["BotSetupService",["setupBots"]]],
   "j":"상장 직후 봇 배치"}],

 [{"k":"nu","t":"③ 유저가 주문한다","s":"HTTP로 한 건씩",
   "g":[["OrderController",["placeOrder"]]]},
  {"k":"live","t":"③ 봇이 5초마다 판단한다","s":"모멘텀·공포형은 판단을 DB에 남긴 뒤 의도를 접수하고, 시장조성봇·실적봇은 걸어 둔 주문을 맞춘다 · 유저 주문 앞뒤에도 시장조성봇 호가를 맞춘다",
   "g":[["BotEngine",["tick"]]],
   "j":"봇 틱"}],

 [{"k":"calc","a":"branch","q":"값이 맞는 반대편 주문이 있나?","e":"있다","t":"④ 체결된다",
   "s":"값·접수 시각·번호 순으로 상대를 고른다",
   "g":[["MatchingEngine",["match"]]],
   "j":"주문 접수 → 체결"},
  {"k":"calc","e":"없다","t":"미체결로 남는다","s":"돈·주식은 잠긴 채 대기 · 최근 체결가는 그대로다",
   "g":[["OrderRepository",["findBestOwnOppositePrice"]]]}],

 [{"k":"out","t":"⑤ 체결이 최근 체결가·현금·보유량을 바꾼다","s":"주문을 낸 것만으로는 값이 움직이지 않는다 — 체결이 나야 바뀐다 · 시장조성봇 순판매량 N과 실적봇 회차 사용량도 같은 트랜잭션에서 바뀐다",
   "g":[["TradeSettler",["settle"]],["Wallet",["deposit"]],["Holding",["addBought"]],
        ["MarketMakerState",["recordMarketSale"]],["ValueTradingCycle",["recordBuyFill"]]]}],

 [{"k":"out","t":"⑥ 체결 결과가 차트와 자산 화면에 실린다","s":"커밋된 체결만 · 메모리 1분봉과 DB 확정 봉 두 길로 간다",
   "g":[["AfterCommitTradeEventListener",["handle"]],["LiveCandlePublisher",["publishChangedCandles"]],
        ["PortfolioValuationService",["totalAssetUnit"]]],
   "j":"주가 — 체결 → 봉 → 차트·실시간"}],

 [{"k":"live","t":"⑦ 다음 봇 실행이 바뀐 값·자산과 새 경기 정보를 읽는다","s":"5초 뒤 회차 · 경기에서 온 사건과 평점도 같은 자리에서 읽는다",
   "g":[["BotContextFactory",["loadTickSnapshot"]]],
   "j":"새 정보가 봇에게 닿기까지"}],

 [{"k":"calc","t":"⑧ 전략 넷이 각자 다시 판단한다","s":"같은 값을 봐도 보는 재료가 달라 결론이 갈린다",
   "g":[["ValueTradingCycleService",["evaluate"],"alt"],["MomentumStrategy",["evaluate"]],
        ["PanicStrategy",["evaluate"]],["MarketMakerOrderManager",["manageOrders"]]],
   "j":"전략 넷은 무엇을 보고 정하나"}],

 [{"k":"out","t":"⑨ 경기가 끝나면 배당받을 보유량을 적어 둔다","s":"이후에 사고팔아도 배당 대상 수량은 이때 값으로 고정된다",
   "g":[["EventIngestService",["onFullTime"]],["DividendService",["onFullTime"]]],
   "j":"경기 종료 → 배당"},
  {"k":"calc","t":"⑨ 실적봇 전망은 FT 스탯이 저장되면 바로 바뀐다","s":"배당 지급(하루 뒤)을 기다리지 않는다 · 마지막 확인이 스탯을 덮으면 같은 경기 정정으로 다시 바뀐다",
   "g":[["StatIngestService",["ingest"]],["ValueTradingCycleService",["loadForecasts"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"out","t":"⑩ 정정 유예 하루 뒤 최종 성적으로 배당을 지급한다","s":"마지막 확인으로 덮은 스탯 · 점수 × 난이도 × 배당 단위",
   "g":[["FixtureSettlementService",["finalCheck","settleFixture"]],["DividendService",["settle"]]],
   "j":"경기 종료 → 배당"}],

 [{"k":"out","t":"⑪ 배당은 보유자 지갑으로 들어간다","s":"FT 시점 수량 × 주당 배당",
   "g":[["Wallet",["deposit"]],["AccountTransactionService",["record"]]]},
  {"k":"calc","t":"⑪ 시장조성봇이 받은 배당은 다음 정합화의 매수 여력이 된다","s":"외부 주문이 없어도 시장조성봇 차례에 호가로 반영된다",
   "g":[["BotOrderService",["manageMarketMakerOrders"]],["MarketMakerOrderManager",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"calc","a":"back","t":"⑫ 바뀐 값·자산·전망으로 ③의 주문 판단이 다시 돈다","s":"여기서 한 바퀴가 닫힌다 · 경기가 없는 날에도 값과 자산만으로 이 고리는 계속 돈다",
   "g":[["BotEngine",["tick"]]],
   "j":"봇 틱"}],
]],


["상장 직후 봇 배치", "상장 트랜잭션 안에서 봇 41개가 한 번에 만들어진다. 시장조성봇은 기준량(총 주식의 30%)의 절반을 주식으로, 나머지 40개 방향성 봇은 예산을 현금과 주식으로 나눠 받는다. 시장조성봇 가격표도 여기서 상장가로 고정된다.", [
 [{"k":"nu","t":"상장이 끝나자마자 이어서 돈다","s":"별도 트랜잭션을 열지 않는다 · 상장이 롤백되면 봇도 함께 사라진다 · 두 시즌 성적 요약을 같이 받는다",
   "g":[["ListingService",["listPlayer"]],["BotSetupService",["setupBots"]]]}],

 [{"k":"calc","t":"① 선수의 출전 기준값 p₀를 정한다","s":"두 시즌 출전율을 70대 30으로 섞는다 · 시즌마다 출전 수를 팀 경기 수로 먼저 자른다 · 자료가 없으면 비워 둔다 · 실제 저장은 배치 마지막에 가격표 상태와 함께",
   "g":[["ValueForecastCalculator",["initialParticipationPpm"]],["Player",["setParticipationBaselinePpm"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"out","t":"② 봇 회원 41개를 만든다","s":"시장조성 1 · 실적 16(보수 5·중립 8·공격 3) · 모멘텀 14 · 공포 10 · 역할은 BOT이라 리더보드에서 빠진다",
   "g":[["BotSetupService",["setupBots","botBatches"]],["MemberRepository",["saveAll"]]]}],

 [{"k":"out","t":"③ 시장조성봇 — 기준량의 절반을 주식으로, 나머지는 현금으로","s":"기준량 = 총 주식 30% · 현금 = 상장가 × (10 + 주지 않은 절반의 주식 수) · 주식 매입 원가는 0",
   "g":[["Holding",["createEmpty","addBought"]],["Wallet",["createEmpty","deposit"]]]},
  {"k":"calc","t":"④ 방향성 봇 40개 — 전략 그룹별로 예산을 나눈다","s":"총액 = 상장가 × 8,200 · 실적 40% · 모멘텀 35% · 공포 25% · 나눠떨어지지 않는 나머지는 표 순서로 1단위씩",
   "g":[["BotSetupService",["botBatches","setupBots"]]]}],

 [{"k":"out","t":"⑤ 방향성 봇마다 예산의 최대 절반을 상장가 주식으로, 나머지를 현금으로","s":"주식 수 = 예산 ÷ (2 × 상장가) 내림 · 주식 매입 원가는 상장가 평가액",
   "g":[["Holding",["createEmpty","addBought"]],["Wallet",["createEmpty","deposit"]],["BotConfig",["create"]]]}],

 [{"k":"calc","t":"⑥ 같은 전략 안에서도 봇마다 성향값을 다르게 준다","s":"실적은 세 성향(반영률·무시 폭·주문 비중·반응 대기) · 모멘텀은 보는 봉 간격(짧음 5개·중간 5개·긺 4개)과 주문 비중 8% · 공포는 투매 비율 30~50%와 반응 대기 10·15·20초",
   "g":[["BotSetupService",["paramsFor","strategyIndexes","valueParams"]]]}],

 [{"k":"out","t":"⑦ 자산이 어디서 왔는지 거래 기록에 남긴다","s":"국고 → 시장조성봇(주식) · 국고 → 방향성 봇(주식) · 유동성 공급 계좌 → 시장조성봇(현금) · 유동성 공급 계좌 → 방향성 봇(현금) 네 묶음",
   "g":[["AccountTransactionService",["record"]]]}],

 [{"k":"out","t":"⑧ 시장조성봇 가격표 상태를 만든다","s":"상장가 P₀ · 반스프레드 H = 0.6% · 단계 Δ = 1% · 단계 수량 Q = 30주를 고정하고 순판매량 N = 0으로 시작",
   "g":[["MarketMakerOrderPlanCalculator",["calculateInitialPriceSettings"]],["MarketMakerState",["create"]],["MarketMakerStateRepository",["save"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"live","t":"⑨ 활성 봇이 5초 순회 대상에 들어간다","s":"만들 때 상태가 ACTIVE라 다음 회차부터 바로 돈다",
   "g":[["BotConfigRepository",["findAllByStatusOrderByBotIdAsc"]],["BotEngine",["tick"]]],
   "j":"봇 틱"}],

 [{"k":"calc","t":"⑩ 첫 호가는 다음 주문이나 시장조성봇 차례의 정합화가 낸다","s":"매도는 상장가 + H부터 · 매수는 상장가 − H − Δ부터 · 방향성 봇이 주식을 들고 있어 처음부터 사는 쪽도 선다",
   "g":[["MarketMakerOrderManager",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],
]],


["평점이 오르면 얼마나 더 사나", "공포형 봇만 쓰는 두 번째 재료다. 평점이 좋아진 만큼만 더 사고, 나빠진 만큼만 더 판다. 같은 평점을 다시 봐도 또 사지는 않는다.", [
 [{"k":"calc","t":"평점 6.5 이상 7.0 미만(1인분)에서는 평점 때문에 매매하지 않는다","s":"평범한 경기력에 반응하지 않는 구간 · 6.5 미만은 bad, 7.0 이상은 good",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","t":"7.0부터 0.1마다 가용 현금의 2%가 매수 예산","s":"7.0이면 한 칸 = 2% · 7.2면 세 칸 = 6%",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","t":"6.5 밑으로 내려가면 0.1마다 보유량의 2%가 매도량","s":"6.45면 한 칸 = 2% · 6.3이면 두 칸 = 4%",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","a":"none","t":"이미 반응한 구간은 빼고 계산한다","s":"이번 주문량 = 지금 칸 수 − 이미 낸 칸 수 · 아래는 새 경기에서 벌어지는 보통의 순서다",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","t":"① 이 경기에서 처음 본 유효 평점이 6.8","s":"기준만 세우고 주문하지 않는다 · 매수·매도 기억이 둘 다 6.8에서 시작한다"},
  {"k":"calc","t":"② 7.2를 보면 세 칸을 산다","s":"7.0 이상 세 칸 − 이미 낸 칸 0 → 현금 6%를 매수 예산으로 잡는다"},
  {"k":"calc","t":"③ 같은 7.2를 다시 봐도 더 사지 않는다","s":"세 칸까지는 이미 반응했다"}],

 [{"k":"calc","t":"④ 7.1로 내렸다가 7.2로 돌아와도 더 사지 않는다","s":"올라간 적 있는 구간이라 새로 오른 칸이 없다"},
  {"k":"calc","t":"⑤ 파는 쪽 기억은 따로 둔다","s":"매수 기억과 매도 기억이 서로를 건드리지 않는다"},
  {"k":"calc","t":"⑥ 새 경기가 되면 그 경기 기억을 새로 시작한다","s":"기억의 키가 (봇, 경기)라서 경기가 바뀌면 새 행이 생기고, 그 경기의 첫 유효 평점에서 다시 시작한다"}],

 [{"k":"calc","a":"none","t":"이 '어디까지 봤는지 기억한 값'을 워터마크라고 부른다","s":"시작값은 그 경기에서 처음 본 유효 평점이다 · 평점을 1,000배 정수로 적는다(6.8 → 6800) · (봇, 경기)마다 DB 한 행에 둔다",
   "g":[["PanicBotState",[]],["PanicBotStateRepository",["save"]]]}],

 [{"k":"calc","t":"DB에서 이 경기의 기억을 꺼낸다","s":"판단용 컨텍스트를 만들 때 읽기만 한다 · 이번에 볼 평점은 아직 안 본 것 중 가장 이른 한 장",
   "g":[["BotContextFactory",["createForOrderDecision","panicInput"]]]},
  {"k":"calc","t":"지금 칸에서 이미 본 칸을 빼 주문량을 낸다","s":"칸 수를 먼저 구한 뒤 빼야 경계에서 오차가 안 생긴다 · 평점 기회마다 근거 키를 만들어 한 번만 쓴다",
   "g":[["PanicStrategy",["evaluate","calculateOrders","acceptOpportunity"]]]},
  {"k":"out","t":"전략이 새 기억을 돌려주고, 판단과 같은 트랜잭션에 저장한다","s":"첫 유효 평점이면 기준만 세우고, 아니면 매수 기억은 올리고 매도 기억은 내린다 · 판단이 롤백되면 기억도 같이 되돌아가 다음 회차에 같은 평점을 다시 본다",
   "g":[["PanicStrategy",["evaluate"]],["BotDecisionService",["savePanicState","saveObservations"]]],
   "j":"봇 틱"}],

 [{"k":"calc","a":"none","t":"평점이 없으면 평점 매매도 기억 갱신도 멈춘다","s":"평점이 빈 장은 첫 관측으로 치지 않는다 · 결장자에게 6.5를 대신 넣는 정산 쪽 규칙을 여기로 끌어오지 않는다. 끌어오면 결장자가 매 회차 6.5로 읽힌다",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","t":"주문을 못 내도 기회는 쓴 것으로 남긴다","s":"0주·비참여 회차·같은 방향 3건 한도면 SKIPPED 근거로 끝낸다 · 되돌리면 같은 평점에 매 회차 다시 발사되고, 나중에 돈이 생겼을 때 지나간 평점에 뒤늦게 반응한다",
   "g":[["PanicStrategy",["acceptOpportunity"]],["BotDecisionService",["saveSignals"]]]},
  {"k":"calc","t":"평점이 구간을 벗어나면 그 평점 근거는 끝난다","s":"매수 근거는 평점이 7.0 아래로, 매도 근거는 6.5 이상으로 돌아오면 무효 · 잔량이 남은 주문은 취소한다",
   "g":[["PanicStrategy",["evaluate","invalidate"]]]}],

 [{"k":"calc","a":"back","t":"사건 반응과 겹치면 한쪽이 생략된다","s":"같은 회차에 사건 주문과 평점 주문이 부딪히는 경우",
   "g":[["PanicStrategy",["evaluate"]]],
   "j":"패닉봇 — 사건과 평점이 겹칠 때"}],
]],


["패닉봇 — 사건과 평점이 겹칠 때", "공포형 봇은 두 재료를 같이 본다. 골·부상 같은 사건과 라이브 평점이다. 한 회차에 둘이 반대 방향이면 사건 쪽이 이긴다.", [
 [{"k":"calc","t":"① 이번에 본 사건을 호재·악재·중립으로 나눈다","s":"방향별로 몇 건인지도 센다",
   "g":[["PanicStrategy",["judge","evaluate"]]]}],

 [{"k":"calc","t":"② 담당 선수 본인인지, 상대 팀인지 본다","s":"본인의 부상·퇴장·징계는 악재 · 본인의 골·도움·복귀는 호재 · 상대 팀의 골은 악재 · 팀 정보가 없으면 상대로 보지 않는다",
   "g":[["PanicStrategy",["judge"]]]},
  {"k":"calc","t":"③ 골 취소·득점자 변경은 원본을 보고 판정한다","s":"이름이 취소라서가 아니라, 취소된 원본이 담당 선수의 골·도움일 때만 악재다",
   "g":[["PanicStrategy",["judge"]]]}],

 [{"k":"calc","a":"branch","q":"이번 회차에 보인 사건은?","e":"악재가 하나라도 있다","t":"④ 악재 방향을 택한다",
   "s":"같이 보인 호재는 버리고 잊는다 — 다음 회차에 되살아나지 않는다",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","e":"호재만 있다","t":"안도 매수를 만든다","s":"가용 현금 × 매수 비중",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","e":"없다","t":"사건 주문은 없다","s":"평점 쪽만 본다",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","t":"⑤ 사건에 대한 주문을 먼저 만든다","s":"매도값 = 기준값 − 투매 비율 · 수량 = 가용 재고 × 투매 비중 · 같은 방향 사건이 여럿이면 비중을 최대 두 배까지 키운다",
   "g":[["PanicStrategy",["evaluate"]],["OrderIntent",[]]]}],

 [{"k":"calc","t":"⑥ 남은 자산으로 평점 주문을 계산한다","s":"사건 주문이 쓰고 남은 현금·재고가 평점 쪽 기준 금액이 된다",
   "g":[["PanicStrategy",["evaluate"]]],
   "j":"평점이 오르면 얼마나 더 사나"}],

 [{"k":"calc","a":"branch","q":"사건 방향과 평점 방향이 어떻게 겹치나?","e":"악재 매도 + 평점 매수","t":"⑦ 평점 매수를 생략한다",
   "s":"악재 직후에 사는 주문이 튀어나오지 않게 · 생략한 평점 기회는 EVENT_PRIORITY 사유의 SKIPPED 근거로 남는다",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","e":"호재 매수 + 평점 매도","t":"⑧ 평점 매도를 생략한다","s":"반대쪽도 같은 규칙으로 막는다",
   "g":[["PanicStrategy",["evaluate"]]]},
  {"k":"calc","e":"같은 방향","t":"⑨ 사건 주문 다음에 평점 주문도 낸다","s":"한 회차에 같은 방향 두 건까지 · 같은 방향 활성 근거 3건 한도는 판단 때와 접수 직전에 두 번 본다",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","t":"⑩ 매수 예산은 수수료까지 포함해 살 수 있는 최대 정수 주수로 바꾼다","s":"값 × 수량 + 올림 수수료가 예산을 넘지 않는 선",
   "g":[["PanicStrategy",["evaluate"]],["Money",["ptToUnit","feeCeilUnit"]]]},
  {"k":"calc","t":"⑪ 계산 결과가 0주면 그 주문만 생략한다","s":"관망이지 실패가 아니다",
   "g":[["PanicStrategy",["evaluate"]]]}],

 [{"k":"calc","a":"none","t":"생략된 평점 반응은 다음 회차에 살아나지 않는다","s":"기억(워터마크)과 관측은 주문을 냈는지와 무관하게 판단 커밋 때 전진한다",
   "g":[["BotDecisionService",["savePanicState","saveObservations"]]],
   "j":"평점이 오르면 얼마나 더 사나"}],

 [{"k":"calc","t":"⑫ 사건 근거는 정정되면 다시 확인한다","s":"근거 사건마다 지금 남은 짝(정정한 말단 → 같은 번호 → 뜻이 같은 행)을 찾는다 · 종류·경기·분·선수·팀 중 하나라도 달라졌으면 무효로 끝내고 잔량을 취소한다",
   "g":[["PanicStrategy",["eventBasisStillValid","sameEventMeaning","invalidate"]]]}],

 [{"k":"out","t":"⑬ 의도는 판단과 함께 저장되고, 접수는 따로 한다","s":"성공·실패는 접수 직전 검사와 주문 서비스가 정한다 · 정상 거절이면 공포형 근거는 REJECTED로 끝난다",
   "g":[["BotDecisionService",["saveDecision"]],["BotOrderService",["submitBotSignal"]],["OrderService",["checkOrderSubmission","placeOrder"]]],
   "j":"주문 접수 → 체결"}],
]],

["전략 넷은 무엇을 보고 정하나", "네 전략은 보는 재료부터 다르다. 평가가를 계산하는 것은 실적봇뿐이고, 경기 사건을 읽는 것은 공포형뿐이다. 모멘텀·공포형은 근거(굴곡 구조·사건·평점)마다 의도를 한 번 고정해 DB에 남기고, 근거가 사라지면 그 주문을 거둔다. 시장조성봇·실적봇은 걸어 둔 주문을 지금 있어야 할 모습으로 맞춘다.", [
 [{"k":"calc","t":"실적봇 — FT 최종 스탯으로 전망을 접는다","s":"출전율 p와 출전 시 배당 q를 경기마다 옮긴다 · 팀 경기당 배당 μ = p × q",
   "g":[["ValueTradingCycleService",["loadForecasts"]],["ValueForecastCalculator",["fold"]]],
   "j":"실적봇 — 전망과 매매 회차"},
  {"k":"calc","t":"평가가 F = μ ÷ 경기당 수익률 0.2%","s":"p₀·q₀가 없으면 F도 없다 — 주문 없이 이유만 남긴다",
   "g":[["ValueForecastCalculator",["fairValuePt"]]]},
  {"k":"calc","t":"자기 주문을 뺀 실제 최우선 호가와 비교한다","s":"매도호가 ≤ 0.90F면 매수 회차 · 매수호가 ≥ 1.25F면 부분 매도 · ≥ 1.50F면 전량 매도",
   "g":[["ValueInvestorStrategy",["buySignal","sellSignal"]],["OrderRepository",["findBestPriceExcludingMember"]]]},
  {"k":"calc","t":"회차 단위로 값과 수량을 정한다","s":"매수값 = min(0.90F, 밴드 상한) · 예산 = 가용 현금 10% · 매도값 = max(기준 × F, 밴드 하한) · 부분 매도 목표 = 보유 25%",
   "g":[["ValueInvestorStrategy",["cycleBuyLimitPt","cycleBuyBudgetUnit","cycleBuyQuantity","cycleSellLimitPt","partialSellTargetQuantity"]]]}],

 [{"k":"calc","t":"모멘텀봇 — DB의 닫힌 봉으로 굴곡 네 개를 찾는다","s":"봉 간격은 봇마다 1분·15분·1시간 · 진행 중인 봉은 뺀다 · 사건도 평점도 보지 않는다",
   "g":[["BotContextFactory",["momentumInput","candleBoundary"]],["MomentumStrategy",["evaluate","closedCandles","normalizedPivots"]]]},
  {"k":"calc","t":"저점 → 고점 → 더 높은 저점 → 더 높은 고점이면 매수, 반대면 매도","s":"주문가는 최근 체결가의 103%·97% · 규모는 가용 현금·가용 주식의 8% · 세 번째 굴곡이 유지 경계다",
   "g":[["MomentumStrategy",["directionOf","signalKey"]]]},
  {"k":"calc","t":"한 구조는 한 번만 쓰고, 경계를 넘으면 접는다","s":"같은 굴곡 구조는 같은 근거 키라 두 번 주문하지 않는다 · 지난 검사 이후 체결이 경계를 넘으면 잔량을 취소하고 되살리지 않는다 · 근거 범위의 봉이 정정되면 무효",
   "g":[["MomentumStrategy",["outside","basisStillValid","invalidate"]]]}],

 [{"k":"calc","t":"시장조성봇 — 순판매량 N과 자기 자산만 본다","s":"값이 오를지 내릴지에 대한 의견이 없다 · 최근 체결가가 아니라 누적으로 판 만큼(N)에 가격을 묶는다",
   "g":[["MarketMakerOrderManager",["manageOrders","snapshot"]]],
   "j":"시장조성봇 — 가격표 정합화"},
  {"k":"calc","t":"N에서 가까운 단계부터 매도·매수 가격표를 만든다","s":"30주마다 1%씩 오른다 · 다음 매도 = N번째 자리 값 · 다음 매수 = 마지막으로 판 자리(N−1) 값 − 2H · 상장가 6,000이면 N=0에서 매도 6,036 · 매수 5,904",
   "g":[["MarketMakerOrderPlanCalculator",["sellLevels","buyLevels","askPricePt"]]]},
  {"k":"calc","t":"걸어 둔 주문과 비교해 유지·취소·신규를 정한다","s":"같은 값·방향·수수료율 주문은 유지해 시간 우선권을 지킨다 · 밴드 밖이나 현금이 모자라면 그 방향을 멈춘다",
   "g":[["MarketMakerOrderPlanCalculator",["plan"]]]},
  {"k":"calc","a":"none","t":"가격표가 없는 옛 종목만 예전 계산을 쓴다","s":"현재값 ± 스프레드 · 재고 치우침만큼 기울인다 · post-only 문으로 낸다",
   "g":[["MarketMakerStrategy",["evaluate"]]]}],

 [{"k":"calc","t":"공포형봇 — 사건과 평점을 본다","s":"네 전략 중 경기 사건을 읽는 것은 이 전략뿐이다 · 사건 묶음·평점마다 근거 키를 만들어 한 번만 쓴다 · 같은 방향 활성 근거는 3건까지 · 근거 사건이 정정돼 뜻이 바뀌면 무효",
   "g":[["PanicStrategy",["evaluate","judge"]]],
   "j":"패닉봇 — 사건과 평점이 겹칠 때"}],

 [{"k":"out","a":"back","t":"모멘텀·공포형 결과는 판단 한 묶음이다","s":"새 의도 · 취소할 주문 · 저장할 상태 · 근거 변경 · 수량 0이면 SKIPPED 근거만 남고 그것이 관망이다 · 저장한 뒤 따로 접수한다 · 시장조성봇·실적봇은 의도 없이 자기 흐름에서 바로 주문한다",
   "g":[["BotDecisionService",["saveDecision"]],["BotOrderService",["submitBotSignal"]]],
   "j":"봇 틱"}],
]],

["시장조성봇 — 가격표 정합화", "시장조성봇은 틱마다 호가를 지우고 다시 내지 않는다. 지금의 순판매량 N과 자산으로 있어야 할 호가를 계산하고, 실제로 걸린 호가와 다른 만큼만 고친다. 주문·취소를 부른 쪽과 같은 트랜잭션·같은 선수 락 안에서 돈다.", [
 [{"k":"nu","t":"유저 주문·정정·취소의 앞뒤","s":"주문은 명령 전·후 · 취소는 후 · OrderService가 남긴 이벤트를 같은 트랜잭션에서 받는다",
   "g":[["OrderService",["placeOrder","cancelOrder","modifyOrder"]],["BotOrderService",["onOrderSubmissionStarted","onOrderBookChanged"]]],
   "j":"주문 접수 → 체결"},
  {"k":"live","t":"모멘텀·공포형 의도 접수의 앞뒤","s":"알림을 끄고 접수하므로 이 서비스가 직접 부른다",
   "g":[["BotOrderService",["submitBotSignal"]]],
   "j":"봇 틱"},
  {"k":"live","t":"봇 주문 일괄 취소 뒤","s":"OFF·은퇴·옛 흐름의 봇 단위 취소 · 10초 청소 · 관리자 강도 변경",
   "g":[["BotOrderService",["cancelActiveOrders","cancelExpiredBotOrders","cancelActiveBotOrders"]]],
   "j":"주문 정정·취소"},
  {"k":"live","t":"시장조성봇 차례","s":"외부 주문이 없어도 상장 직후·재시작·배당으로 바뀐 자산을 호가로 옮긴다",
   "g":[["BotEngine",["tick"]],["MarketMakerStrategy",["manageOrders"]],["BotOrderService",["manageMarketMakerOrders"]]],
   "j":"봇 틱"},
  {"k":"live","t":"실적봇 회차 판단의 앞뒤·은퇴 뒤","s":"회차 주문이 호가창을 바꾸므로",
   "g":[["ValueTradingCycleService",["evaluate","finish","retire"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"calc","t":"한곳으로 모인다","s":"호출부가 선수 락을 먼저 잡았다 · 여기서는 트랜잭션을 열지 않는다",
   "g":[["MarketMakerStrategy",["manageOrders"]],["MarketMakerOrderManager",["manageOrders"]]]}],

 [{"k":"calc","a":"branch","q":"이 종목은?","e":"가격표 상태 없음 · 거래 중단","t":"아무것도 하지 않는다",
   "s":"가격표가 없는 옛 종목은 봇 틱의 예전 계산이 맡는다 · 중단 종목은 새 주문을 받을 수 없다",
   "g":[["MarketMakerStateRepository",["findById"]]]},
  {"k":"out","e":"봇 강도 OFF","t":"시장조성봇 주문을 모두 정상 취소한다","s":"N과 가격표는 그대로 둔다 · 공백 이유 DISABLED",
   "g":[["OrderService",["cancelOrder"]],["MarketMakerState",["recordOrderBlockReasons"]]]},
  {"k":"calc","e":"LOW · HIGH","t":"아래 바퀴를 돈다","s":"LOW라고 수량을 줄이지 않는다",
   "g":[["MarketMakerOrderManager",["manageOrders"]]]}],

 [{"k":"calc","t":"① 이번 바퀴의 입력을 모은다","s":"지갑·보유 행을 잠가 읽는다 · 국고 잔량 · 밖에 풀린 주식 = 총 주식 − 국고 − 시장조성봇 보유 · 접수 밴드 · 수수료율 · 걸린 시장조성봇 주문과 남은 예약금",
   "g":[["MarketMakerOrderManager",["snapshot","activeOrderList"]],["AccountTransactionService",["getTreasuryShares"]],
        ["OrderExecutor",["priceBand","currentFeeRateBp","remainingBuyReservationUnit"]]]}],

 [{"k":"calc","t":"② 있어야 할 호가와 걸린 호가를 맞춰 계획한다","s":"팔 수 있는 최대 = 시장조성봇 보유 + 국고 · 살 수 있는 최대 = 밖에 풀린 주식 · 현금 한도 = 가용 + 예약",
   "g":[["MarketMakerOrderPlanCalculator",["plan","sellLevels","buyLevels"]]]},
  {"k":"calc","t":"같은 값·방향·수수료율 주문은 유지한다","s":"시간 우선권을 지킨다 · 수수료율이 바뀐 뒤의 옛 주문은 유지하지 않는다",
   "g":[["MarketMakerOrderPlanCalculator",["plan","keepExistingOrders"]]]},
  {"k":"calc","t":"밴드 밖이거나 현금이 모자라면 그 방향을 멈춘다","s":"먼 단계로 건너뛰지 않는다 · 멈춘 이유를 방향별로 남긴다",
   "g":[["MarketMakerOrderPlanCalculator",["plan","affordableQuantity"]],["MarketMakerOrderBlockReason",[]]]}],

 [{"k":"out","t":"③ 계획에 없는 주문을 먼저 취소한다","s":"자산을 풀고, 새 주문이 자기 반대 주문과 부딪히지 않게 · 알림 끔",
   "g":[["OrderService",["cancelOrder"]]]}],

 [{"k":"out","t":"④ 새 매도에 모자란 주식만 국고에서 옮겨 온다","s":"산 것이 아니라 이관이라 N은 그대로 · 매입 원가 0 · 거래 기록에 남는다",
   "g":[["MarketMakerOrderManager",["replenishFromTreasury"]],["AccountTransactionService",["recordTreasuryTransfer"]],["Holding",["addBought"]]]}],

 [{"k":"out","t":"⑤ 가까운 값부터 매도 → 매수 순으로 낸다","s":"일반 지정가 주문 · 알림 끔 · post-only가 아니라 상대가 있으면 체결된다",
   "g":[["MarketMakerOrderManager",["submitLevels"]],["OrderService",["placeOrder"]]],
   "j":"주문 접수 → 체결"}],

 [{"k":"calc","a":"branch","q":"방금 낸 주문이 바로 체결됐나?","e":"아니다","t":"끝낸다","s":"방향별 공백 이유와 시각을 남긴다",
   "g":[["MarketMakerState",["recordOrderBlockReasons"]]]},
  {"k":"calc","e":"체결됐다","t":"N이 바뀌었으니 남은 계획을 버리고 ①부터 다시","s":"매도에서 체결되면 매수 제출도 건너뛴다 · 체결은 밖의 대기 주문을 줄이므로 바퀴마다 앞으로 간다",
   "g":[["MarketMakerOrderManager",["manageOrders"]],["TradeSettler",["settle"]],["MarketMakerState",["recordMarketSale","recordMarketPurchase"]]]}],

 [{"k":"fail","a":"none","t":"1,000바퀴 안에 끝나지 않으면 예외로 멈춘다","s":"정상 흐름에서는 닿지 않는 상한",
   "r":"빈 호가로 조용히 성공 처리하지 않고 부른 명령 전체를 되돌린다. 유저 주문이면 그 주문도 실패하고, 봇 틱이면 그 봇만 건너뛴다",
   "g":[["MarketMakerOrderManager",["manageOrders"]]]}],
]],

["실적봇 — 전망과 매매 회차", "실적봇은 FT 최종 스탯으로 선수의 팀 경기당 배당 전망을 만들고, 실제 호가가 그 평가가 F보다 충분히 싸거나 비쌀 때 회차를 연다. 회차는 예산이나 목표 수량이 정해진 한 번의 매수·매도이며, 틱마다 주문을 지우지 않고 이어 간다.", [
 [{"k":"live","t":"틱마다 한 번 — 실적봇 전망을 만든다","s":"봇 순회 전 · 종목 OFF여도 만든다(판단에서 취소·중단을 처리하려고)",
   "g":[["BotEngine",["tick"]],["ValueTradingCycleService",["loadForecasts"]]],
   "j":"봇 틱"}],

 [{"k":"ext","t":"FT 최종 스탯을 읽는다","s":"종료·정산 보류·정산 완료·배당 취소 경기 · VOID와 진행 중은 뺀다 · 경기·선수당 한 행이라 정정이 오면 최신 값만 보인다 · 배당 지급을 기다리지 않는다",
   "g":[["PlayerMatchStatRepository",["findForecastObservations"]]]},
  {"k":"calc","t":"경기 점수 S를 배당 정산과 같은 계산기로 낸다","s":"출전 시간·골·도움·평점·퇴장",
   "g":[["ValueTradingCycleService",["toObservation"]],["StatScoreCalculator",["calculateMilli"]]]}],

 [{"k":"calc","t":"시작값 — 상장 때 동결한 p₀와 거기서 구한 q₀","s":"q₀ = 배당 단가 × 상장 기대 점수 ÷ p₀ · 저장하지 않고 매번 다시 구한다",
   "g":[["ValueForecastCalculator",["initialPlayingDividendUnit"]]]},
  {"k":"calc","t":"경기 시간순으로 접는다","s":"p ← 출전 1 · 결장 0으로 옮긴다(αp) · 출전 경기에서만 q ← S × 배당 단가로 옮긴다(αq) · p₀ = 0이면 첫 출전 경기가 q의 시작",
   "g":[["ValueForecastCalculator",["fold","updateParticipationPpm","updatePlayingDividendUnit","observedPlayingDividendUnit"]]]},
  {"k":"calc","t":"μ = p × q · F = μ ÷ 0.2%","s":"선수·αp·αq가 같은 봇들은 한 번 계산해 나눠 쓴다",
   "g":[["ValueForecastCalculator",["expectedDividendUnit","fairValuePt"]]]}],

 [{"k":"live","t":"봇 차례 — 회차를 판단한다","s":"LOW면 참여 회차에만 · 새 매수 예산에 LOW 배율을 곱한다",
   "g":[["ValueInvestorStrategy",["manageOrders"]],["ValueTradingCycleService",["evaluate"]]]},
  {"k":"out","t":"LOW 종목에서 재고가 0이면 은퇴한다","s":"주문을 정상 취소 · 열린 회차를 RETIRED로 닫는다 · 봇 RETIRED · 시장조성봇 호가를 맞춘다",
   "g":[["ValueInvestorStrategy",["retire"]],["ValueTradingCycleService",["retire"]],["BotConfig",["retire"]]]}],

 [{"k":"calc","t":"① 선수 행을 잠그고 시장조성봇 호가부터 맞춘다","s":"거래 중인 종목이 아니면 끝 · 회차 판단이 최신 호가창을 보게",
   "g":[["PlayerRepository",["findWithLockById"]],["MarketMakerStrategy",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"calc","a":"branch","q":"판단할 수 있나?","e":"종목 OFF","t":"주문을 취소하고 회차를 중단한다","s":"예산·목표·사용량은 그대로 둔다 · 다시 켜면 이어 간다 · 이유 DISABLED",
   "g":[["ValueTradingCycleService",["cancelOrders"]],["ValueTradingCycle",["suspend"]]]},
  {"k":"calc","e":"F가 없다","t":"주문하지 않는다","s":"p₀·q₀가 없음 · 이유 INSUFFICIENT_BASELINE",
   "g":[["ValueTradingCycleService",["evaluate"]]]},
  {"k":"calc","e":"F가 있다","t":"아래로 간다","s":"중단했던 회차를 먼저 다시 연다",
   "g":[["ValueTradingCycle",["resume"]]]}],

 [{"k":"calc","a":"branch","q":"직전에 본 전망과 비교하면?","e":"그대로","t":"주문·회차를 유지한다","s":"걸린 회차 주문은 틱마다 지우지 않는다",
   "g":[["ValueBotState",["applyForecast"]]]},
  {"k":"out","e":"새 FT 경기","t":"주문을 취소하고 열린 회차를 닫는다","s":"종료 이유 NEW_FORECAST · F가 직전보다 내려갔으면 새 매수를 잠그고, 아니면 푼다",
   "g":[["ValueBotState",["applyForecast"]],["ValueTradingCycle",["close"]]]},
  {"k":"out","e":"같은 경기 정정","t":"주문만 취소한다","s":"남은 예산·목표로 다시 판단 · 내려갔으면 잠그되 정정만으로 풀지 않는다",
   "g":[["ValueBotState",["applyForecast"]],["ValueTradingCycleService",["cancelOrders"]]]}],

 [{"k":"out","t":"회차에 연결되지 않은 이 봇의 주문은 거둔다","s":"예전 방식에서 남은 주문 · 방금 닫힌 회차의 주문",
   "g":[["ValueTradingCycleService",["cancelOrphanOrders","cycleId"]]]}],

 [{"k":"calc","t":"② 자기 주문을 뺀 실제 최우선 호가를 읽는다","s":"호가가 없으면 비교하지 않는다 · 접수 밴드와 수수료율도 같이 읽는다",
   "g":[["OrderRepository",["findBestPriceExcludingMember"]],["OrderExecutor",["priceBand","currentFeeRateBp"]]]}],

 [{"k":"out","t":"③ 값이 F로 돌아왔으면 그 회차를 닫는다","s":"매수 회차는 매도호가 ≥ F · 매도 회차는 매수호가 ≤ F · 그 회차 주문을 취소 · 종료 이유 PRICE_RETURNED",
   "g":[["ValueTradingCycleService",["cancelOrders"]],["ValueTradingCycle",["close"]]]}],

 [{"k":"calc","a":"branch","q":"새 회차를 여나?","e":"매수호가 ≥ 1.50F","t":"전량 매도 회차","s":"목표 = 예약 포함 총보유 · 부분 매도 회차가 있으면 주문을 취소하고 SUPERSEDED로 넘긴다",
   "g":[["ValueInvestorStrategy",["sellSignal"]],["ValueTradingCycle",["openSell"]]]},
  {"k":"calc","e":"매수호가 ≥ 1.25F","t":"부분 매도 회차","s":"매도 회차가 없을 때만 · 목표 = 총보유 25%(최소 1주)",
   "g":[["ValueInvestorStrategy",["sellSignal","partialSellTargetQuantity"]],["ValueTradingCycle",["openSell"]]]},
  {"k":"calc","e":"매도호가 ≤ 0.90F","t":"매수 회차","s":"예산 = 가용 현금 10% × 강도 배율로 고정 · 매수 잠금·밴드 밖·예산 부족이면 열지 않고 이유만 남긴다",
   "g":[["ValueInvestorStrategy",["buySignal","cycleBuyLimitPt","cycleBuyBudgetUnit","cycleBuyQuantity"]],["ValueTradingCycle",["openBuy"]]]}],

 [{"k":"out","t":"④ 열린 회차에 걸린 주문이 없고 신호가 여전하면 잔여분을 낸다","s":"수량은 회차 예산·목표로 정한다(매수 한도 min(0.90F, 밴드 상한), 매도 하한 max(기준 × F, 밴드 하한)) · 실제 지정가는 반대 호가를 쌓아 그 수량이 채워지는 마지막 값으로 고르고, 모자라면 한도에 건다 · 알림을 끄고 매칭 전에 회차 연결을 남긴다 · 전량 매도 회차는 전량 신호일 때만",
   "g":[["ValueTradingCycleService",["submit","activeCycleOrderList"]],["ValueTradingCycle",["remainingBudgetUnit","remainingTargetQuantity"]],
        ["BotOrderPriceCalculator",["effectiveLimitPt","selectPrice"]],["OrderRepository",["findOppositePriceLevels"]],["OrderService",["placeOrder"]]],
   "j":"주문 접수 → 체결"},
  {"k":"fail","t":"접수가 거절되면 사용량을 늘리지 않는다","s":"거절 코드를 보류 이유로 남긴다 · 매도값이 밴드 상한을 넘으면 SELL_PRICE_BAND",
   "r":"다음 틱에 같은 회차에서 다시 판단한다",
   "g":[["ValueTradingCycleService",["submit"]]]}],

 [{"k":"out","t":"⑤ 체결되면 회차 사용량이 는다","s":"매수는 대금 + 매수 수수료 · 매도는 수량 · 예산·목표를 다 써도 회차는 값이 돌아오거나 새 경기가 올 때까지 열려 있다",
   "g":[["TradeSettler",["settle"]],["ValueTradingCycle",["recordBuyFill","recordSellFill"]]]}],

 [{"k":"out","t":"⑥ 시장조성봇 호가를 다시 맞추고 보류 이유를 저장한다","s":"판단이 어느 갈래로 끝나도 여기를 지난다",
   "g":[["ValueTradingCycleService",["finish"]],["MarketMakerStrategy",["manageOrders"]],["ValueBotState",["recordHold"]]],
   "j":"시장조성봇 — 가격표 정합화"}],
]],


["봇 기억 — 언제 생기고 언제 지워지나", "받은 라이브 평점과 옛 흐름의 관측·값 이력은 메모리에만 있다. 공포형이 본 입력과 판단 상태, 모멘텀 상태, 주문 근거, 시장조성봇 가격표, 실적봇 회차는 DB에 있다. 무엇이 경기 종료로 지워지고 무엇이 서버를 껐다 켤 때 사라지는지, 지워진 뒤 무엇부터 다시 시작하는지 나눠 본다.", [
 [{"k":"out","t":"받은 평점 기록","s":"경기·선수·스냅샷 번호가 키 · 경기 트랜잭션이 커밋된 뒤에 들어온다 · 같은 키가 다시 오면 처음 값만 남는다 · DB에는 없다",
   "g":[["BotInputLifecycle",["updateRating","snapshotRatings"]]]},
  {"k":"calc","t":"지우는 때 — VOID는 바로, 종료는 정리 대기로","s":"종료 시각 + 5분이 지났고, 그 경기 평점을 아직 안 본 활성 공포형 봇이 없을 때 · 다음 봇 실행이 시작될 때 지운다 · 정리 대기 경기에는 새 평점을 더 받지 않는다",
   "g":[["BotInputLifecycle",["markFixtureClosing","clearExpiredClosingFixtures","fixtureObserved","clearFixture"]]]}],

 [{"k":"out","t":"공포형이 본 입력","s":"봇·입력 종류(평점·사건)·키마다 DB 한 행 · 판단이 커밋될 때 같은 트랜잭션에 남는다 · 커밋 뒤 메모리에도 본 것으로 표시한다",
   "g":[["BotDecisionService",["saveObservations"]],["BotInputObservationRepository",["save"]],["BotInputLifecycle",["markRatingObserved"]]]},
  {"k":"calc","t":"다시 켠 뒤 — DB 관측에서 이어 본다","s":"메모리 표시는 사라져도 DB 관측이 남아 같은 평점·사건을 다시 새 정보로 받지 않는다 · 근거 관리를 시작한 시각 이전에 받은 사건은 보지 않는다",
   "g":[["BotContextFactory",["panicInput","observedInputKeys"]]]}],

 [{"k":"out","t":"공포형 경기별 상태","s":"(봇, 경기)마다 DB 한 행 · 평점 기준·매수·매도 워터마크·팀 문맥 · 판단과 같은 트랜잭션에 저장한다 · 경기가 끝나도 지우지 않는다",
   "g":[["BotDecisionService",["savePanicState"]],["PanicBotStateRepository",["save"]]],
   "j":"평점이 오르면 얼마나 더 사나"},
  {"k":"out","t":"모멘텀 상태","s":"봇마다 DB 한 행 · 쓴 굴곡 근거·방향·유지 경계·지난 체결 검사 위치 · 재기동 뒤에도 같은 구조를 두 번 쓰지 않는다",
   "g":[["BotDecisionService",["saveMomentumState"]],["MomentumBotStateRepository",["save"]]]}],

 [{"k":"out","t":"주문 근거","s":"모멘텀·공포형의 의도마다 DB 한 행 · 고정 가격·수량·예산·근거 키 · PENDING → PLACED, 또는 SKIPPED·REJECTED·INVALIDATED로 끝난다 · 주문과 매칭 전에 이어진다",
   "g":[["BotDecisionService",["saveSignals"]],["BotOrderSignal",["link","placed","reject","invalidate"]]]},
  {"k":"calc","t":"다시 켠 뒤 — PENDING은 다음 회차에 다시 접수한다","s":"이미 주문이 이어져 있으면(응답 유실) 다시 접수하지 않고 PLACED로만 바꾼다 · 근거가 살아 있는 주문은 그대로 걸려 있다",
   "g":[["BotOrderService",["submitBotSignal"]],["BotContextFactory",["loadSignals"]]],
   "j":"봇 틱"}],

 [{"k":"out","t":"옛 흐름의 메모리 관측","s":"가격표 없는 옛 시장조성봇 같은 메모리 경로 · 봇별 본 사건 번호·본 평점 키·워터마크 · 노출되는 순간 생긴다 · 경기 정리 때 그 경기 몫이 같이 지워진다 · 서버를 끄면 사라진다",
   "g":[["BotInputLifecycle",["observeRating","recordEvent","hasSeenEvent","clearFixture"]]]},
  {"k":"calc","t":"지운 뒤 — 노출 하한이 옛 사건을 막는다","s":"메모리 경로는 서버 기동 시각 이전에 받은 사건을 보지 않는다 · 그래서 기록이 비어도 옛 골이 한꺼번에 터지지 않는다",
   "g":[["BotInputLifecycle",["initialize","startedAt"]],["BotContextFactory",["create"]]]}],

 [{"k":"out","t":"값 이력","s":"선수별 줄 · 봇 실행마다 한 칸씩 쌓인다 · 옛 설정(lookbackTicks)에만 필요한 길이를 남긴다 · 활성 봇이 없으면 통째로 비운다",
   "g":[["BotContextFactory",["loadTickSnapshot","readLookbackTicks"]],["BotInputLifecycle",["captureReferencePriceHistory"]]]},
  {"k":"calc","t":"지금 모멘텀은 이 이력을 쓰지 않는다","s":"DB의 닫힌 봉과 체결을 읽으므로 재기동 뒤에도 바로 판단한다",
   "g":[["BotContextFactory",["momentumInput"]]]}],

 [{"k":"out","t":"순회 시작점","s":"엔진이 가진 숫자 하나 · 회차마다 1씩 는다 · 서버를 끄면 0으로 돌아간다",
   "g":[["BotEngine",["tick"]]]},
  {"k":"out","t":"DB에 남는 것 — 봇 계정·지갑·보유·전략 설정·주문","s":"서버를 껐다 켜도 그대로다 · 옛 흐름의 미체결 주문은 다음 회차의 취소부터 다시 걸린다",
   "g":[["BotConfigRepository",["findAllByStatusOrderByBotIdAsc"]],["BotOrderService",["cancelActiveOrders"]]]}],

 [{"k":"out","t":"시장조성봇 가격표 상태","s":"종목마다 한 행 · 상장 때 생긴다 · 고정 가격표(P₀·H·Δ·Q)와 순판매량 N · 체결마다 N이 바뀐다 · 지우는 동작이 없다",
   "g":[["MarketMakerState",["create","recordMarketSale","recordMarketPurchase","recordOrderBlockReasons"]]]},
  {"k":"calc","t":"다시 켠 뒤 — 같은 N으로 같은 가격표를 다시 계산한다","s":"걸려 있던 호가 중 가격표와 맞는 것은 유지되고 나머지만 고친다 · 첫 시장조성봇 차례나 첫 주문에서 맞춰진다",
   "g":[["BotOrderService",["manageMarketMakerOrders"]],["MarketMakerOrderManager",["manageOrders"]]],
   "j":"시장조성봇 — 가격표 정합화"}],

 [{"k":"out","t":"실적봇 전망 추적 상태와 매매 회차","s":"봇마다 마지막으로 반영한 전망·반영 경기 수·매수 잠금 · 회차마다 예산·목표와 체결 사용량 · 주문 ↔ 회차 연결",
   "g":[["ValueBotState",["create","applyForecast","recordHold"]],["ValueTradingCycle",["openBuy","openSell","close"]],
        ["ValueTradingCycleOrderRepository",["save"]]]},
  {"k":"calc","t":"다시 켠 뒤 — 새 경기인지 정정인지 이어서 가린다","s":"전망은 매 회차 처음부터 다시 접지만, 직전에 본 전망이 DB에 있어 같은 경기를 새 경기로 착각하지 않는다 · 열린 회차와 그 주문도 그대로 이어진다",
   "g":[["ValueTradingCycleService",["evaluate"]]],
   "j":"실적봇 — 전망과 매매 회차"}],

 [{"k":"calc","a":"none","t":"경기 종료 때 평점을 바로 지우지 않는 이유","s":"반응 지연과 추가 대기가 있는 봇은 마지막 평점을 아직 못 봤을 수 있다 · 시간만 지나서는 지우지 않고, 대상 공포형 봇이 모두 본 뒤에 지운다",
   "g":[["BotInputLifecycle",["markFixtureClosing","clearExpiredClosingFixtures","fixtureObserved"]],
        ["LiveEventPollingScheduler",["pollLiveFixtures"]]]},
  {"k":"calc","t":"DB 기록은 경기 정리로 지우지 않는다","s":"평점 메모리만 비운다 · 공포형 관측·경기별 상태·근거와 사건 행은 남는다",
   "g":[["BotInputLifecycle",["clearFixture"]]]}],
]],

["한 응답이 사건과 평점으로 갈라진다", "경기 하나의 응답 한 장이 어떻게 사건 표와 평점 기억으로 나뉘고, 다시 봇 앞에서 만나는지 예시 하나로 끝까지 따라간다. 아래 번호는 모두 설명용으로 지어낸 값이고 실제 수신 기록이 아니다.", [
 [{"k":"nu","t":"설명용 예시 — 응답 한 장 안에 사건과 선수 스탯이 같이 온다",
   "s":"API 경기 번호 1208039 · 우리 DB 경기 번호 900 · API 선수 번호 306 · API 팀 번호 50 · 30분 일반 득점 · 평점 7.35",
   "x":"{\n  \"fixture\": {\"id\": 1208039},\n  \"events\": [{\n    \"time\": {\"elapsed\": 30, \"extra\": 0},\n    \"team\": {\"id\": 50},\n    \"player\": {\"id\": 306},\n    \"assist\": {\"id\": null},\n    \"type\": \"Goal\",\n    \"detail\": \"Normal Goal\"\n  }],\n  \"players\": [{\n    \"team\": {\"id\": 50},\n    \"players\": [{\n      \"player\": {\"id\": 306},\n      \"statistics\": [{\"games\": {\"rating\": \"7.35\"}}]\n    }]\n  }]\n}",
   "g":[["ApiFootballFixtureProvider",["fetchByIds"]]]}],

 [{"k":"live","t":"① 라이브 폴링이 이번 회차 시각을 한 번 잡는다","s":"이 시각 하나를 이번 회차의 모든 경기·모든 선수가 같이 쓴다",
   "x":"receivedAt          = 폴링 시작 시각\nreceivedAt.toEpochMilli()\n                    = 1789102800000",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]],
   "j":"라이브 폴링"}],

 [{"k":"ext","t":"② 경기 번호를 묶어 응답을 받는다","s":"API 경기 번호로 조회한다 · 우리 DB 번호 900은 API가 모른다",
   "x":"fetchByIds([\"1208039\"])\n  → Map<\"1208039\", FixtureSnapshot>",
   "g":[["ApiFootballFixtureProvider",["fetchByIds","normalizeFixture"]]]},
  {"k":"calc","t":"③ 응답 한 건을 FixtureSnapshot으로 바꾼다","s":"상태·대진·킥오프와 함께, 사건 목록과 선수 스탯 목록을 손대지 않은 채로 들고 간다",
   "x":"FixtureSnapshot\n  externalFixtureId   = \"1208039\"\n  status              = LIVE\n  eventListNode       = events  (그대로)\n  playerStatListNode  = players (그대로)",
   "g":[["ApiFootballFixtureProvider",["normalizeFixture"]],["ApiFootballFixtureData",[]]]}],

 [{"k":"calc","t":"④ 경기 행을 잠그고 내부 번호로 처리한다","s":"여기서부터 우리 DB 경기 번호 900을 쓴다 · 진행 중이고 난이도 w가 동결돼 있어야 아래로 간다",
   "x":"pollFixture(fixtureId = 900, snapshot, receivedAt)\n  fixture.getId()                = 900   (우리 DB)\n  fixture.getExternalFixtureId() = \"1208039\" (API)",
   "g":[["LiveEventPollingScheduler",["pollFixture"]],["FixtureRepository",["findWithLockById"]],["Fixture",["markLive"]]]}],

 [{"k":"calc","a":"none","t":"⑤ 같은 응답 하나를 경기 트랜잭션 안에서 스탯 → 사건 순으로 처리하고, 평점은 커밋 뒤에 넘긴다","s":"API를 두 번 부르는 것도, 두 스레드가 동시에 도는 것도 아니다 · 스탯은 StatLine 목록으로 바꿔 돌려받기만 한다 · 경기 트랜잭션이 커밋된 뒤에야 그 목록이 봇 메모리로 간다",
   "x":"// 경기 트랜잭션 안\nList<StatLine> statLineList = pollStats(fixture, snapshot, false);\neventProvider.ingestSnapshot(900, snapshot.eventListNode());\nreturn new PollResult(NONE, statLineList);\n\n// 커밋 뒤 (pollLiveFixtures)\nresult.statLineList().forEach(line -> botInputLifecycle.updateRating(...));",
   "g":[["LiveEventPollingScheduler",["pollFixture","pollStats","pollLiveFixtures"]],["ApiFootballEventProvider",["ingestSnapshot"]]]}],

 [{"k":"calc","e":"평점 경로","t":"⑥ 선수·팀·평점을 읽어 StatLine으로 만든다","s":"팀 블록의 팀 번호로 홈·원정을 먼저 확정하고, 그 팀의 선수 행을 펼친다",
   "x":"normalize() → normalizeTeam()\n\n\"7.35\" → new BigDecimal(\"7.35\")\n          .movePointRight(3)\n          .intValueExact()   = 7350\n\nStatLine\n  externalPlayerId = 306\n  externalTeamId   = 50\n  ratingMilli      = 7350",
   "g":[["ApiFootballMatchStatProvider",["normalize","normalizeTeam","parseRatingMilli"]],["StatLine",[]]]},
  {"k":"calc","e":"사건 경로","t":"⑥ 사건 한 건의 필드를 읽는다","s":"배열 순서와 선수 이름은 다시 받을 때 달라질 수 있어 키 재료로 쓰지 않는다",
   "x":"normalizeEvent(item, fixtureId = 900)\n  minute           = 30\n  extra            = \"0\"\n  teamId           = 50\n  externalPlayerId = 306\n  type             = \"Goal\"\n  detail           = \"Normal Goal\"\n  externalAssistId = null",
   "g":[["ApiFootballEventProvider",["ingestSnapshot","normalizeEvent"]]]}],

 [{"k":"calc","e":"평점 경로","t":"⑦ 이번 회차의 평점 묶음 번호를 만든다","s":"공급자 · API 경기 번호 · 이번 폴링 시각 세 조각이다 · 커밋 뒤 평점을 넘길 때 만든다",
   "x":"\"API_FOOTBALL|\" + fixture.getExternalFixtureId()\n        + \"|\" + receivedAt.toEpochMilli()\n\n= API_FOOTBALL|1208039|1789102800000\n  └────┬────┘ └──┬──┘ └──────┬──────┘\n    공급자   API 경기 번호  이번 폴링 시각",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]]},
  {"k":"calc","e":"사건 경로","t":"⑦ 사건의 외부 식별자를 만든다","s":"필드 조합으로만 만든다 · 이 안에 폴링 시각이 들어가지 않는다 — 같은 사건을 다시 받아도 같은 문자열이 나와야 하기 때문이다",
   "x":"EventKey.with(GOAL)\n\n= 900|30|0|50|306|Goal|Normal Goal|null|GOAL\n  │   │  │ │  │   │    │           │    └ 우리 이벤트 종류\n  │   │  │ │  │   │    │           └ 도움 선수(없으면 null)\n  │   │  │ │  │   │    └ API 상세\n  │   │  │ │  │   └ API 종류\n  │   │  │ │  └ API 선수 번호\n  │   │  │ └ API 팀 번호\n  │   │  └ 추가시간\n  │   └ 발생 분\n  └ 우리 DB 경기 번호",
   "g":[["ApiFootballEventProvider",["normalizeEvent"]],["NormalizedEvent",[]]]}],

 [{"k":"out","e":"평점 경로","t":"⑧ 선수마다 키를 만들어 메모리 평점 기억에 넣는다","s":"묶음 번호에는 선수 번호가 없다 · 같은 회차에 받은 그 경기 선수들이 같은 묶음 번호를 함께 쓰고, 선수 구분은 키의 선수 번호가 한다 · 0분 출전인데 평점이 0으로 오면 평점 없음으로 넣는다",
   "x":"RatingKey                       ← 키\n  fixtureId        = 900\n  externalPlayerId = 306\n  ratingSnapshotId = \"API_FOOTBALL|1208039|1789102800000\"\n\nRatingSnapshot                  ← 값\n  externalTeamId   = 50\n  ratingMilli      = 7350\n  receivedAt       = 이번 폴링 시각\n\n이 키와 값 한 쌍이 ratingMap의 Map.Entry 하나다.\n따로 만들어지는 객체가 아니라, 맵에 담긴 짝을 부르는 이름이다.",
   "g":[["BotInputLifecycle",["updateRating"]],["BotSnapshotData",[]]]},
  {"k":"calc","e":"사건 경로","t":"⑧ 이 경기의 기존 사건과 대조한다","s":"이미 있는 외부 식별자는 새 사건이 아니다 · 정정(취소·득점자 변경)은 옛 사건을 가리키는 새 행으로 들어간다",
   "x":"기존 활성 사건 = findActiveEventsByFixtureIdAndProvider(900, \"API_FOOTBALL\")\n신규 = 이번 응답에는 있고 기존에는 없는 externalEventId",
   "g":[["ApiFootballEventProvider",["ingestSnapshot","resolveNewEventList"]],["PlayerMatchEventRepository",["findActiveEventsByFixtureIdAndProvider"]]]}],

 [{"k":"out","e":"평점 경로","t":"⑨ 같은 키가 다시 오면 처음 값을 지킨다","s":"덮어쓰지 않는다 · 종료 뒤 정리를 기다리는 경기에는 새 평점을 아예 넣지 않는다",
   "x":"ratingMap.putIfAbsent(key, new RatingSnapshot(50, 7350, receivedAt));",
   "g":[["BotInputLifecycle",["updateRating"]]]},
  {"k":"out","e":"사건 경로","t":"⑨ 새 사건만 DB에 저장한다","s":"저장하는 순간 DB 내부 번호가 생긴다 · 여기 적히는 시각은 폴링 시작 시각이 아니라 저장 시각이다",
   "x":"PlayerMatchEvent\n  id              = 4871   ← DB가 매기는 내부 번호\n  provider        = \"API_FOOTBALL\"\n  externalEventId = \"900|30|0|50|306|Goal|Normal Goal|null|GOAL\"\n  fixture         = 900\n  externalPlayerId= 306\n  eventType       = GOAL\n  minute          = 30\n  receivedAt      = 저장 시각",
   "g":[["EventIngestService",["ingest"]],["PlayerMatchEvent",[]]]}],

 [{"k":"calc","a":"none","t":"사건에는 번호가 둘이고 쓰임이 다르다","s":"하나는 중복을 가리는 문자열, 하나는 봇이 추적에 쓰는 DB 번호다 · 둘을 같은 '이벤트 번호'로 묶어 부르면 안 된다",
   "x":"externalEventId  \"900|30|0|50|306|Goal|Normal Goal|null|GOAL\"\n   → 공급자와 함께 \"이 사건을 이미 받았나\"를 가린다 (UNIQUE)\n\nPlayerMatchEvent.id  4871\n   → 봇이 본 사건을 기억하는 번호\n   → 봇별 추가 대기 = floorMod(hash(botId, 4871), 지터 폭)\n\n평점 쪽 추가 대기는 번호가 아니라 묶음 번호로 계산한다\n   → floorMod(hash(botId, \"API_FOOTBALL|1208039|1789102800000\"), 지터 폭)",
   "g":[["EventIngestService",["ingest"]],["BotContextFactory",["create","isVisible"]]]}],

 [{"k":"calc","a":"back","t":"⑩ 봇 실행에서 둘이 다시 만난다","s":"사건은 DB에서 전부 읽어 정정된 원본을 걷어내고, 평점은 메모리 기억을 그대로 복사해 간다",
   "x":"DB의 PlayerMatchEvent ─┐\n                       ├→ loadTickSnapshot() → createForOrderDecision() → panicInput()\n메모리의 ratingMap ─────┘        → BotContext → PanicStrategy.evaluate()",
   "g":[["BotContextFactory",["loadTickSnapshot","createForOrderDecision","panicInput"]],["BotInputLifecycle",["snapshotRatings"]]],
   "j":"봇 틱"}],

 [{"k":"calc","t":"⑪ 모였다고 모든 봇에게 바로 가는 것은 아니다","s":"봇마다 담당 선수가 다르고, 볼 수 있게 되는 시각도 다르다 · 아래는 평점 한 장을 고르는 순서다",
   "x":"① 담당 선수 306의 평점 항목만 남긴다\n② 이 봇이 이미 본 키(DB 관측)는 뺀다\n③ 수신 시각 + 기본 대기 + 추가 대기가 지난 것만 남긴다\n④ 남은 것 중 가장 먼저 수신된 한 장을 고른다\n⑤ 수신 시각이 같으면 묶음 번호 문자열 순서로 고른다\n⑥ 남은 것이 없으면 이번에 전달할 평점은 없다",
   "g":[["BotContextFactory",["panicInput","earliestVisibleRating","isVisible"]]]},
  {"k":"out","t":"⑫ 고른 한 장을 전략에 넘기고, 판단이 커밋될 때 본 기록과 기억을 남긴다","s":"이 경기 첫 유효 평점이면 기준만 세우고 주문하지 않는다 · 관측과 새 기억은 판단과 같은 트랜잭션에 저장된다",
   "x":"PanicStrategy.evaluate()\n  ratingMilli = 7350, 이 경기 첫 유효 평점 → 기준만 세움\n\n저장(같은 트랜잭션)\n  bot_input_observation  RATING · 900:306:API_FOOTBALL|1208039|1789102800000\n  panic_bot_state        buy = 7350, sell = 7350",
   "g":[["PanicStrategy",["evaluate"]],["BotDecisionService",["saveObservations","savePanicState"]]],
   "j":"평점이 오르면 얼마나 더 사나"}],

 [{"k":"live","a":"none","t":"두 번째 장면 — 다음 회차에 같은 내용을 다시 받는다","s":"골도 그대로, 평점도 7.35 그대로라고 하자 · 이번 회차 시각만 바뀐다",
   "x":"receivedAt.toEpochMilli() = 1789103100000",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]]]}],

 [{"k":"calc","e":"평점 경로","t":"평점 — 새 기록으로 보관된다","s":"묶음 번호에 폴링 시각이 들어 있어 키가 달라진다 · 값이 같아도 다른 한 장이다",
   "x":"API_FOOTBALL|1208039|1789103100000\n\nRatingKey(900, 306, 위 묶음 번호) → 새 Map.Entry",
   "g":[["LiveEventPollingScheduler",["pollLiveFixtures"]],["BotInputLifecycle",["updateRating"]]]},
  {"k":"calc","e":"사건 경로","t":"사건 — 같은 사건이라 추가되지 않는다","s":"구성 필드가 같으니 외부 식별자도 같다 · 기존 대조에서 신규가 아니고, 저장 직전 검사도 한 번 더 막는다",
   "x":"900|30|0|50|306|Goal|Normal Goal|null|GOAL   ← 첫 번째와 같은 문자열\n\nexistsByProviderAndExternalEventId(...) = true → 무시",
   "g":[["ApiFootballEventProvider",["resolveNewEventList"]],["EventIngestService",["ingest"]],
        ["PlayerMatchEventRepository",["existsByProviderAndExternalEventId"]]]}],

 [{"k":"calc","a":"none","t":"새 평점 기록이 생겼다고 새 주문이 나오는 것은 아니다","s":"네 가지는 서로 다른 사건이다 · 이 예시의 7.35는 good 구간이지만 첫 장에서 이미 기준으로 잡혔다",
   "x":"새 기록으로 저장됨   ratingMap에 새 Map.Entry가 생겼다\n      ↓\n봇이 볼 시간이 됨    수신 시각 + 기본 대기 + 추가 대기가 지났다\n      ↓\n봇이 판단함          전략이 이 평점으로 계산했다\n      ↓\n필요할 때 주문함     7350은 이미 기억한 칸(7350)과 같아 이번엔 주문 없음\n                     (새로 오른 칸이 있어야 주문이 나간다)",
   "g":[["PanicStrategy",["evaluate"]],["BotContextFactory",["panicInput"]]],
   "j":"평점이 오르면 얼마나 더 사나"}],
]],


]


# 사이드바 분류 — [분류 이름, [흐름 제목, ...]]. 여기 없는 흐름은 "기타"로 들어간다
GROUPS = [
 ["전체", ["시장이 한 바퀴 도는 길", "경기 하나가 배당까지 — 전체 흐름"]],
 ["경기 · 데이터 수집", ["매일 경기 등록", "경기 전 확인 — 킥오프 30분 전", "odds 스냅샷 → 난이도 w",
   "라이브 폴링", "리플레이 재생", "수기 입력 — 게임마스터"]],
 ["정산 · 배당", ["경기 종료 → 배당", "정산 보류·해제"]],
 ["관리자 개입", ["관리자가 경기·명단을 확정한다", "종료 뒤 누락 선수 보완"]],
 ["장애 · 복구", ["장애 · 서버가 죽었다 살아날 때"]],
 ["시장 · 주문 · 주가", ["주문 접수 → 체결", "주문 정정·취소", "주가 — 체결 → 봉 → 차트·실시간"]],
 ["봇", ["봇 틱", "새 정보가 봇에게 닿기까지", "한 응답이 사건과 평점으로 갈라진다", "전략 넷은 무엇을 보고 정하나",
   "시장조성봇 — 가격표 정합화", "실적봇 — 전망과 매매 회차", "평점이 오르면 얼마나 더 사나", "패닉봇 — 사건과 평점이 겹칠 때",
   "정산 결과·뉴스 → 봇 기대치 E[s]", "봇 기억 — 언제 생기고 언제 지워지나"]],
 ["선수 · 상장", ["상장 전 준비 데이터", "선수 상장", "상장 직후 봇 배치"]],
 ["회원 · 자산 · 운영", ["회원가입·로그인·요청 인증", "총자산 → 일별 스냅샷 → 리더보드",
   "저자산 충전 보너스", "알림", "거래 기록 무결성 검증"]],
]
