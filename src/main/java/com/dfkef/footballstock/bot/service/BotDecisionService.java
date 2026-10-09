package com.dfkef.footballstock.bot.service;

import lombok.extern.slf4j.Slf4j;
import com.dfkef.footballstock.bot.domain.BotInputObservation;
import com.dfkef.footballstock.bot.domain.BotOrderSignal;
import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.domain.MomentumBotState;
import com.dfkef.footballstock.bot.domain.PanicBotState;
import com.dfkef.footballstock.bot.domain.PanicBotStateId;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Observation;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.repository.BotInputObservationRepository;
import com.dfkef.footballstock.bot.repository.BotOrderSignalRepository;
import com.dfkef.footballstock.bot.repository.MomentumBotStateRepository;
import com.dfkef.footballstock.bot.repository.PanicBotStateRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 모멘텀·패닉 판단 결과의 상태·관측·고정 주문 근거를 저장한다.
 * <p>
 * <b>왜 따로 있나</b>
 * <ul>
 *   <li>{@code BotOrderService}는 락·취소·접수 순서를 짜는 일만 한다.</li>
 *   <li>판단 결과를 어느 표에 어떻게 남길지는 이 클래스가 맡는다.</li>
 *   <li>그래서 저장 규칙이 한곳에 모인다. 같은 근거 키는 다시 만들지 않고, 확정된 수량·예산·가격을 보존하고, 관측은 한 번만 남긴다.</li>
 * </ul>
 * <p><b>무엇을 어디에 남기나</b>
 * <ul>
 *   <li>모멘텀 상태 → {@code momentum_bot_state}(경계·검사 위치·마지막 구조)</li>
 *   <li>패닉 상태 → {@code panic_bot_state}(경기별 첫 평점 여부·평점 상한·하한)</li>
 *   <li>입력 관측 → {@code bot_input_observation}(이미 본 평점·사건)</li>
 *   <li>주문 근거 → {@code bot_order_signal}(새 근거는 PENDING·SKIPPED로 생성, 기존 근거는 INVALIDATED만 반영)</li>
 * </ul>
 * <p>
 * <b>호출하는 곳</b> — {@code BotOrderService.applyBotDecision}이 선수 락을 잡고 주문 취소를 마친 뒤 호출한다.
 * 주문 실행이나 전략 판단은 하지 않으며, 호출자의 트랜잭션에 참여해 취소와 저장이 함께 커밋·롤백되게 한다.
 * 저장한 상태와 근거는 {@code BotContextFactory}가 다음 Context를 만들 때 복구한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BotDecisionService {

    private final MomentumBotStateRepository momentumBotStateRepository;
    private final PanicBotStateRepository panicBotStateRepository;
    private final BotInputObservationRepository botInputObservationRepository;
    private final BotOrderSignalRepository botOrderSignalRepository;
    private final ObjectMapper objectMapper;

    /**
     * 판단 상태·관측·고정 근거를 같은 트랜잭션에 저장하고 접수할 PENDING ID를 반환한다.
     * <p>
     * 선수 락과 주문 취소는 호출자가 먼저 처리한다. 저장 실패는 전파해 앞선 취소·예약 해제도 함께 롤백한다.
     * 새 트랜잭션을 만들지 않으며, 트랜잭션 없이 호출하면 실패한다.
     *
     * @param botId 판단한 봇 회원 ID
     * @param playerId 담당 선수 ID
     * @param strategy 설정에 저장한 전략 종류
     * @param decision 전략의 판단 결과. 주문 취소 ID는 호출자가 처리한 것이므로 여기서는 실행하지 않는다
     * @param now 호출자가 확정한 저장 시각. 모든 저장 항목에 같은 시각을 사용한다
     * @return 이 봇·종목의 모든 PENDING 근거 ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> saveDecision(long botId, long playerId, BotStrategyType strategy, Decision decision,
                                   Instant now) {
        /*
            1단계: 전략이 계산한 모멘텀·패닉 상태를 기록한다
         */
        saveMomentumState(botId, playerId, decision, now);
        savePanicState(botId, playerId, decision, now);

        /*
            2단계: 아직 기록되지 않은 입력 관측을 저장한다
         */
        saveObservations(botId, decision.observations(), now);

        /*
            3단계: 같은 근거를 중복 생성하지 않고, 호출자가 확정한 고정 의도를 저장한다
         */
        saveSignals(botId, playerId, strategy, decision.signals(), now);

        log.debug("Bot decision saved. botId={}, playerId={}, strategy={}, signalCount={}, observationCount={}",
                botId, playerId, strategy, decision.signals().size(), decision.observations().size());

        /*
            4단계: 이전에 남은 의도까지 포함해 다음 접수 단계의 대상을 돌려준다
         */
        return botOrderSignalRepository.findByBotIdAndPlayerIdOrderByIdAsc(botId, playerId)
                .stream()
                .filter(signal -> signal.getStatus() == BotOrderSignalStatus.PENDING)
                .map(BotOrderSignal::getId)
                .toList();
    }

    /** 원래 굴곡 근거의 JSON과 모멘텀 상태를 함께 저장한다. 호출: {@link #saveDecision}. */
    private void saveMomentumState(long botId, long playerId, Decision decision, Instant now) {
        if (decision.momentumState() != null) {
            MomentumBotState state = momentumBotStateRepository.findById(botId)
                    .orElseGet(() -> new MomentumBotState(botId, playerId));

            state.record(
                    decision.momentumState(),
                    objectMapper.writeValueAsString(decision.momentumState().basis()),
                    now);
            momentumBotStateRepository.save(state);
        }
    }

    /** 경기별 평점 기준·워터마크·팀 문맥을 저장한다. 호출: {@link #saveDecision}. */
    private void savePanicState(long botId, long playerId, Decision decision, Instant now) {
        if (decision.panicState() != null) {
            PanicBotState state = panicBotStateRepository.findById(new PanicBotStateId(
                            botId, decision.panicState().fixtureId()))
                    .orElseGet(() -> new PanicBotState(
                            botId, playerId, decision.panicState().fixtureId()));

            state.record(decision.panicState(), now);
            panicBotStateRepository.save(state);
        }
    }

    /** 이미 기록한 입력은 다시 저장하지 않는다. 메모리 관측 확정은 호출자의 커밋 뒤에 수행한다. */
    private void saveObservations(long botId, List<Observation> observations, Instant now) {
        for (Observation observation : observations) {
            if (!botInputObservationRepository.existsByBotIdAndInputKindAndInputKey(
                    botId, observation.kind(), observation.key())) {
                botInputObservationRepository.save(new BotInputObservation(
                        botId, observation, now));
            }
        }
    }

    /** 기존 근거는 무효화만 반영하고, 새 근거는 고정 수량·예산과 원래 판단 JSON으로 저장한다. */
    private void saveSignals(long botId, long playerId, BotStrategyType strategy, List<Signal> signals,
                             Instant now) {
        for (Signal proposed : signals) {
            /*
                1단계: 이미 저장된 근거면 무효화만 반영한다
             */
            Optional<BotOrderSignal> existing = botOrderSignalRepository.findByBotIdAndSignalKey(botId, proposed.key());
            if (existing.isPresent()) {
                if (proposed.status() == BotOrderSignalStatus.INVALIDATED) {
                    existing.get().invalidate(proposed.reason(), now);
                }
                // 같은 근거에는 예산을 다시 배정하거나 종료 상태를 되살리지 않는다.
                continue;
            }

            /*
                2단계: 저장된 적 없는 근거의 종료 요청은 끝낼 대상이 없으므로 버린다
             */
            if (proposed.status() == BotOrderSignalStatus.INVALIDATED) {
                continue;
            }

            /*
                3단계: 호출자가 수량·예산·최초 지정가를 확정한 의도와 원래 판단 JSON을 저장한다.
                      LOW 배율과 실제 호가 선택은 BotOrderService가 저장 전에 한 번만 처리한다
             */
            botOrderSignalRepository.save(BotOrderSignal.create(botId, playerId, strategy, proposed,
                    objectMapper.writeValueAsString(proposed), now));
        }
    }
}
