package com.castleops.game;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RedisGameStore {

    private static final DefaultRedisScript<Long> SAVE_GAME = new DefaultRedisScript<>("""
            local currentVersion = redis.call('HGET', KEYS[1], 'version')

            if ARGV[1] == 'create' then
                if redis.call('EXISTS', KEYS[1]) == 1 then
                    return 0
                end
            elseif currentVersion ~= ARGV[1] then
                return 0
            end

            redis.call('HSET', KEYS[1], 'version', ARGV[2], 'game', ARGV[3])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public RedisGameStore(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public Optional<SavedGame> find(UUID gameId) {
        String json = redis.<String, String>opsForHash().get(key(gameId), "game");

        if (json == null) {
            return Optional.empty();
        }

        return Optional.of(objectMapper.readValue(json, SavedGame.class));
    }

    public boolean create(SavedGame game) {
        if (game.version() != 0) {
            throw new IllegalArgumentException("A new game must start at version 0");
        }

        return write(game, "create");
    }

    public boolean update(SavedGame game, long expectedVersion) {
        if (expectedVersion < 0 || game.version() != expectedVersion + 1) {
            throw new IllegalArgumentException("An update must advance the version by one");
        }

        return write(game, Long.toString(expectedVersion));
    }

    private boolean write(SavedGame game, String expectedVersion) {
        Long result = redis.execute(
                SAVE_GAME,
                List.of(key(game.gameId())),
                expectedVersion,
                Long.toString(game.version()),
                objectMapper.writeValueAsString(game)
        );

        return Long.valueOf(1).equals(result);
    }

    private String key(UUID gameId) {
        return "castleops:game:" + gameId;
    }
}