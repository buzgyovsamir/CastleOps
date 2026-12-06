package com.castleops.game.websocket;

import com.castleops.game.api.dto.GameResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class GameUpdateRedisConfig {

    @Bean
    public ChannelTopic gameUpdatesTopic() {
        return new ChannelTopic("castleops:game-updates");
    }

    @Bean
    public RedisMessageListenerContainer gameUpdatesListener(
            RedisConnectionFactory connectionFactory,
            ChannelTopic gameUpdatesTopic,
            ObjectMapper objectMapper,
            SimpMessagingTemplate messagingTemplate
    ) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);

        container.addMessageListener((message, pattern) -> {
            GameResponse game = objectMapper.readValue(message.getBody(), GameResponse.class);
            messagingTemplate.convertAndSend("/topic/games/" + game.gameId(), game);
        }, gameUpdatesTopic);

        return container;
    }
}
