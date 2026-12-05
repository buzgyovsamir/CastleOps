package com.castleops.game;

import com.castleops.chess.model.Move;
import com.castleops.chess.model.Position;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RedisGameStoreTest {

    @Test
    void shouldRestoreGameAndRejectAnUpdateBasedOnAnOldVersion() {
        var connection = new LettuceConnectionFactory("localhost", 6379);
        connection.afterPropertiesSet();

        UUID gameId = UUID.randomUUID();
        UUID white = UUID.randomUUID();
        UUID black = UUID.randomUUID();

        try {
            var redis = new StringRedisTemplate(connection);
            var store = new RedisGameStore(redis, JsonMapper.builder().build());

            try {
                GameSession game = new GameSession(gameId, white);
                assertThat(store.create(game.save())).isTrue();
                assertThat(store.create(game.save())).isFalse();

                game.join(black);
                assertThat(store.update(game.save(), 0)).isTrue();

                GameSession stale = GameSession.restore(store.find(gameId).orElseThrow());

                game.makeMoveAndGetSnapshot(white, move("e2", "e4"));
                assertThat(store.update(game.save(), 1)).isTrue();

                stale.makeMoveAndGetSnapshot(white, move("d2", "d4"));
                assertThat(store.update(stale.save(), 1)).isFalse();

                SavedGame saved = store.find(gameId).orElseThrow();
                assertThat(saved).isEqualTo(game.save());

                GameSession restored = GameSession.restore(saved);
                restored.makeMoveAndGetSnapshot(black, move("e7", "e5"));
                assertThat(store.update(restored.save(), 2)).isTrue();
                assertThat(store.find(gameId)).contains(restored.save());
            } finally {
                redis.delete("castleops:game:" + gameId);
            }
        } finally {
            connection.destroy();
        }
    }

    private static Move move(String from, String to) {
        return new Move(Position.fromAlgebraic(from), Position.fromAlgebraic(to));
    }
}