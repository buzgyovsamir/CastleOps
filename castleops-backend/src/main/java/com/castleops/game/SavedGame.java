package com.castleops.game;

import com.castleops.chess.model.Move;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record SavedGame(
        UUID gameId,
        UUID whitePlayerId,
        UUID blackPlayerId,
        long version,
        List<Move> moves
) {
    public SavedGame {
        Objects.requireNonNull(gameId, "Game ID cannot be null");
        Objects.requireNonNull(whitePlayerId, "White player ID cannot be null");
        moves = List.copyOf(moves);
    }
}