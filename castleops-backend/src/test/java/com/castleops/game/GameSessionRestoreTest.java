package com.castleops.game;

import com.castleops.chess.model.Move;
import com.castleops.chess.model.Position;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GameSessionRestoreTest {

    @Test
    void shouldRestoreGameAndAllowBlackToReply() {
        UUID white = UUID.randomUUID();
        UUID black = UUID.randomUUID();
        GameSession original = new GameSession(UUID.randomUUID(), white);

        original.join(black);
        original.makeMoveAndGetSnapshot(white, move("e2", "e4"));

        SavedGame saved = original.save();
        GameSession restored = GameSession.restore(saved);

        assertThat(restored.getSnapshot()).isEqualTo(original.getSnapshot());

        Move reply = move("e7", "e5");
        assertThat(restored.makeMoveAndGetSnapshot(black, reply))
                .isEqualTo(original.makeMoveAndGetSnapshot(black, reply));

        assertThat(restored.save().version()).isEqualTo(3);
        assertThat(saved.moves()).hasSize(1);
    }

    @Test
    void shouldRestoreGameThatIsWaitingForBlack() {
        GameSession original = new GameSession(UUID.randomUUID(), UUID.randomUUID());

        GameSession restored = GameSession.restore(original.save());

        assertThat(restored.getSnapshot()).isEqualTo(original.getSnapshot());
        restored.join(UUID.randomUUID());
        assertThat(restored.getStatus()).isEqualTo(GameSessionStatus.IN_PROGRESS);
    }

    private static Move move(String from, String to) {
        return new Move(Position.fromAlgebraic(from), Position.fromAlgebraic(to));
    }
}