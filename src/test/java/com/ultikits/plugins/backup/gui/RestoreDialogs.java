package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.Confirm;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import org.bukkit.entity.Player;

import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Inject every close reason and retain the raw intent for message-key assertions. */
public final class RestoreDialogs {
    private record Prompt(Player viewer, Confirm intent, CompletableFuture<UiResult<Boolean>> result)
            implements UiSession<Boolean> {
        public boolean isOpen() { return !result.isDone(); }
        public void close() { result.complete(new UiResult.Closed<>(CloseReason.CLOSED_BY_CODE)); }
    }

    private Prompt current;

    public void install(ForceRestoreConfirmPage page) throws ReflectiveOperationException {
        UiService ui = mock(UiService.class);
        when(ui.show(any(Player.class), any(Confirm.class))).thenAnswer(call -> {
            if (current != null && current.isOpen()) {
                dismiss(CloseReason.REPLACED);
            }
            current = new Prompt(call.getArgument(0), call.getArgument(1), new CompletableFuture<>());
            return current;
        });
        var field = ForceRestoreConfirmPage.class.getDeclaredField("ui");
        field.setAccessible(true);
        field.set(page, ui);
    }

    public boolean openFor(Player viewer) {
        return current != null && current.viewer() == viewer && current.isOpen();
    }

    public Confirm dialog() { return current.intent(); }

    public void answer(boolean yes) { current.result().complete(new UiResult.Completed<>(yes)); }

    public void dismiss(CloseReason reason) { current.result().complete(new UiResult.Closed<>(reason)); }
}
