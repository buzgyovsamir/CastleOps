package com.castleops.game;

import com.castleops.chess.model.Move;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
public final class GameService {

    private final RedisGameStore gameStore;

    public GameService(RedisGameStore gameStore) {
        this.gameStore = gameStore;
    }

    public GameSnapshot createGame(UUID creatorId) {
        Objects.requireNonNull(creatorId, "Creator ID cannot be null");

        while (true) {
            GameSession session = new GameSession(UUID.randomUUID(), creatorId);

            if (gameStore.create(session.save())) {
                return session.getSnapshot();
            }
        }
    }

    public GameSnapshot getGame(UUID gameId) {
        return GameSession.restore(findGame(gameId)).getSnapshot();
    }

    public GameSnapshot joinGame(UUID gameId, UUID playerId) {
        Objects.requireNonNull(playerId, "Player ID cannot be null");

        SavedGame saved = findGame(gameId);
        GameSession session = GameSession.restore(saved);
        session.join(playerId);

        return saveUpdate(session, saved.version());
    }

    public GameSnapshot makeMove(UUID gameId, UUID playerId, Move move) {
        Objects.requireNonNull(playerId, "Player ID cannot be null");
        Objects.requireNonNull(move, "Move cannot be null");

        SavedGame saved = findGame(gameId);
        GameSession session = GameSession.restore(saved);

        if (!session.makeMove(playerId, move)) {
            throw new IllegalArgumentException("The move is not legal");
        }

        return saveUpdate(session, saved.version());
    }

    private SavedGame findGame(UUID gameId) {
        Objects.requireNonNull(gameId, "Game ID cannot be null");

        return gameStore.find(gameId)
                .orElseThrow(() -> new GameNotFoundException(gameId));
    }

    private GameSnapshot saveUpdate(GameSession session, long expectedVersion) {
        if (!gameStore.update(session.save(), expectedVersion)) {
            throw new IllegalStateException(
                    "The game changed before this update could be saved"
            );
        }

        return session.getSnapshot();
    }
}