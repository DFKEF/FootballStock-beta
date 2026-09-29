package com.dfkef.footballstock.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * 선수별 실시간 봉을 STOMP 목적지로 구독할 수 있도록 WebSocket 메시지 경로를 설정한다.
 *
 * <p>클라이언트는 {@code /ws}로 연결한 뒤
 * {@code /topic/players/{playerId}/candles}를 구독한다.</p>
 *
 * <p><b>보내는 곳</b> — {@code LiveCandlePublisher}가 바뀐 봉만 골라 이 목적지로 보낸다.
 * 서버 메모리 안의 간단한 브로커라 서버 한 대 안에서만 전달된다.</p>
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /**
     * {@code /topic} 목적지의 구독 관계와 메시지 전달을 담당할 메모리 브로커를 활성화한다.
     *
     * @param registry 메시지 브로커 경로 설정 객체
     */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
    }

    /**
     * 클라이언트가 최초 STOMP 연결에 사용할 WebSocket 엔드포인트를 등록한다.
     *
     * @param registry STOMP WebSocket 엔드포인트 등록 객체
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws");
    }
}