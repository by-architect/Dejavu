/* Any copyright is dedicated to the Public Domain.
http://creativecommons.org/publicdomain/zero/1.0/ */

package org.mozilla.geckoview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.View;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mozilla.gecko.IGeckoEditableChild;
import org.mozilla.gecko.util.ThreadUtils;

@RunWith(AndroidJUnit4.class)
public class GeckoEditableTest {
  private final Handler ui = ThreadUtils.getUiHandler();
  private final HandlerThread thread = new HandlerThread("TestInputConnection");
  private Handler background;
  private GeckoSession session;
  private GeckoEditable editable;

  @Before
  public void setUp() throws Exception {
    thread.start();
    background = new Handler(thread.getLooper());
    final FutureTask<GeckoEditable> create =
        new FutureTask<>(
            () -> {
              session = new GeckoSession();
              final GeckoEditable client = new GeckoEditable(session);
              final View view =
                  new View(InstrumentationRegistry.getInstrumentation().getTargetContext());
              client.setListener(new GeckoInputConnection(session, view, client));
              return client;
            });
    ui.post(create);
    editable = create.get(5, TimeUnit.SECONDS);
  }

  @After
  public void tearDown() {
    thread.quitSafely();
  }

  private Looper inputLooper() throws Exception {
    final FutureTask<Looper> task = new FutureTask<>(Looper::myLooper);
    editable.postToInputConnection(task);
    return task.get(5, TimeUnit.SECONDS);
  }

  @Test
  public void switchBackToUiWithoutFocusOrGeckoReply() throws Exception {
    editable.setInputConnectionHandler(background);
    assertSame(background.getLooper(), inputLooper());
    editable.setInputConnectionHandler(ui);
    assertSame(ui.getLooper(), inputLooper());
  }

  @Test
  public void focusedSwitchRebindsInputToUiWithoutGeckoReply() throws Exception {
    final CompletableFuture<Handler> rebound = new CompletableFuture<>();
    final GeckoSession.TextInputDelegate delegate =
        new GeckoSession.TextInputDelegate() {
          @Override
          public void restartInput(final GeckoSession session, final int reason) {
            if (reason == RESTART_REASON_CONTENT_CHANGE) {
              rebound.complete(editable.setInputConnectionHandler(ui));
            }
          }
        };
    InstrumentationRegistry.getInstrumentation()
        .runOnMainSync(() -> session.getTextInput().setDelegate(delegate));
    editable.setInputConnectionHandler(background);
    assertSame(background.getLooper(), inputLooper());

    final FutureTask<Handler> request =
        new FutureTask<>(
            () -> {
              editable.icNotifyIME(
                  IGeckoEditableChild.Stub.asInterface(new Binder()),
                  SessionTextInput.EditableListener.NOTIFY_IME_OF_FOCUS);
              return editable.setInputConnectionHandler(ui);
            });
    editable.postToInputConnection(request);
    assertSame(background, request.get(5, TimeUnit.SECONDS));
    assertSame(ui, rebound.get(5, TimeUnit.SECONDS));
  }

  @Test
  public void editsStayInOrderAcrossSwitch() throws Exception {
    final FutureTask<String> result = new FutureTask<>(() -> editable.getEditable().toString());
    editable.postToInputConnection(
        () -> {
          editable.postToInputConnection(() -> editable.getEditable().append("a"));
          editable.setInputConnectionHandler(background);
          editable.postToInputConnection(() -> editable.getEditable().append("b"));
          editable.postToInputConnection(result);
        });
    assertEquals("ab", result.get(5, TimeUnit.SECONDS));
  }

  @Test
  public void newerRequestSupersedesPendingSwitch() throws Exception {
    final FutureTask<Looper> queued = new FutureTask<>(Looper::myLooper);
    editable.postToInputConnection(
        () -> {
          editable.setInputConnectionHandler(background);
          editable.postToInputConnection(queued);
          editable.setInputConnectionHandler(ui);
        });
    assertSame(ui.getLooper(), queued.get(5, TimeUnit.SECONDS));
    assertSame(ui.getLooper(), inputLooper());
  }
}
