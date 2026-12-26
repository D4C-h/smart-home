package edu.home.api;

import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.databind.json.JsonMapper;

@Component
public class AiVoiceClient {

  private static final String ASR_MODEL = "paraformer-realtime-v2";
  private static final String TTS_MODEL = "sambert-zhide-v1";
  static final int MAX_RECORDING_BYTES = 30 * 16000 * 2;
  private final JsonMapper json = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(5))
    .followRedirects(HttpClient.Redirect.NEVER)
    .build();
  private final URI asrUrl;
  private final String key;
  public AiVoiceClient(
    @Value("${AI_VOICE_ENABLED:true}") boolean enabled,
    @Value("${AI_BASE_URL:}") String chatUrl,
    @Value("${AI_API_KEY:}") String key,
    @Value("${AI_ASR_URL:}") String asrUrl
  ) {
    this.key = key.strip();

    URI base = endpoint(chatUrl, "https", "http");
    String workspace =
      base != null && base.getHost().endsWith(".maas.aliyuncs.com")
        ? base.getHost()
        : "";
    this.asrUrl = enabled
      ? endpoint(
          asrUrl.isBlank() && !workspace.isEmpty()
            ? "wss://" + workspace + "/api-ws/v1/inference"
            : asrUrl,
          "wss",
          "ws"
        )
      : null;
  }

  boolean canTranscribe() {
    return asrUrl != null && !key.isBlank();
  }

  private static boolean loopback(URI uri) {
    return Set.of("127.0.0.1", "localhost").contains(uri.getHost());
  }

  static URI endpoint(String value, String secure, String local) {
    try {
      URI uri = URI.create(value.strip());
      if (
        uri.getHost() != null &&
        uri.getUserInfo() == null &&
        uri.getFragment() == null &&
        uri.getQuery() == null &&
        (secure.equals(uri.getScheme()) ||
          (local.equals(uri.getScheme()) && loopback(uri)))
      ) return uri;
    } catch (IllegalArgumentException ignored) {
      // A missing or invalid endpoint leaves that feature unavailable.
    }
    return null;
  }

  String transcribe(byte[] pcm) {
    try (var stream = openRecognition()) {
      for (int offset = 0; offset < pcm.length; offset += 3200) {
        stream.send(
          ByteBuffer.wrap(pcm, offset, Math.min(3200, pcm.length - offset))
        );
        if (offset + 3200 < pcm.length) Thread.sleep(100);
      }
      return stream.finish();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new Failure("语音识别已中断");
    }
  }

  private WebSocket connect(VoiceTask listener) {
    var connecting = http
      .newWebSocketBuilder()
      .connectTimeout(Duration.ofSeconds(5))
      .header("Authorization", "Bearer " + key)
      .buildAsync(asrUrl, listener);
    return awaitRecognition(connecting, 6);
  }

  byte[] synthesize(String text) {
    var task = new VoiceTask(true);
    WebSocket socket = connect(task);
    try {
      var payload = Map.<String,Object>of("task_group","audio","task","tts",
        "function","SpeechSynthesizer","model",TTS_MODEL,
        "parameters",Map.of("format","mp3","sample_rate",16000),
        "input",Map.of("text",text));
      awaitRecognition(socket.sendText(command("run-task",task.taskId,payload),true),5);
      awaitRecognition(task.result,30);
      if (task.audio.size()==0) throw new Failure("未收到合成语音");
      return task.audio.toByteArray();
    } finally { socket.abort(); }
  }

  RecognitionStream openRecognition() {
    var listener = new VoiceTask(false);
    var taskId = listener.taskId;
    WebSocket socket = connect(listener);
    try {
      awaitRecognition(
        socket.sendText(
          command(
            "run-task",
            taskId,
            Map.of(
              "task_group",
              "audio",
              "task",
              "asr",
              "function",
              "recognition",
              "model",
              ASR_MODEL,
              "parameters",
              Map.of("format", "pcm", "sample_rate", 16000),
              "input",
              Map.of()
            )
          ),
          true
        ),
        5
      );
      awaitRecognition(listener.started, 8);
      return new RecognitionStream(socket, listener);
    } catch (RuntimeException e) {
      socket.abort();
      throw e;
    }
  }

  final class RecognitionStream implements AutoCloseable {

    private final WebSocket socket;
    private final VoiceTask listener;

    RecognitionStream(WebSocket socket, VoiceTask listener) {
      this.socket = socket;
      this.listener = listener;
    }

    void send(ByteBuffer pcm) {
      if (listener.result.isDone()) {
        awaitRecognition(listener.result, 1);
        return;
      }
      awaitRecognition(socket.sendBinary(pcm, true), 5);
    }

    String finish() {
      if (!listener.result.isDone()) awaitRecognition(
        socket.sendText(
          command("finish-task", listener.taskId, Map.of("input", Map.of())),
          true
        ),
        5
      );
      return awaitRecognition(listener.result, 10).strip();
    }

    @Override
    public void close() {
      socket.abort();
    }
  }

  private static <T> T awaitRecognition(
    CompletableFuture<T> future,
    int seconds
  ) {
    try {
      return future.get(seconds, TimeUnit.SECONDS);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof Failure failure) throw failure;
      if (e.getCause() instanceof WebSocketHandshakeException handshake) {
        throw providerFailure(handshake.getResponse().statusCode(), "");
      }
      throw new Failure("语音识别服务暂时不可用");
    } catch (TimeoutException e) {
      future.cancel(true);
      throw new Failure("语音识别超时，请重试或直接输入文字");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new Failure("语音识别已中断");
    }
  }

  private String command(
    String action,
    String taskId,
    Map<String, Object> payload
  ) {
    return json.valueToTree(
      Map.of(
        "header",
        Map.of("action", action, "task_id", taskId, "streaming", "tts".equals(payload.get("task")) ? "out" : "duplex"),
        "payload",
        payload
      )
    ).toString();
  }

  private final class VoiceTask implements WebSocket.Listener {

    private final String taskId = UUID.randomUUID().toString().replace("-", "");
    private final java.io.ByteArrayOutputStream audio;
    private final CompletableFuture<Void> started = new CompletableFuture<>();
    private final CompletableFuture<String> result = new CompletableFuture<>();
    private final StringBuilder frame = new StringBuilder();
    private final Map<Long, String> sentences = new TreeMap<>();

    VoiceTask(boolean synthesis) {
      audio = synthesis ? new java.io.ByteArrayOutputStream() : null;
    }

    @Override public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
      if (audio == null || audio.size()+data.remaining()>4_000_000) {
        fail(new Failure("合成音频异常或过长"));
        socket.abort();
      } else {
        byte[] chunk = new byte[data.remaining()];
        data.get(chunk);
        audio.writeBytes(chunk);
        socket.request(1);
      }
      return null;
    }

    @Override
    public CompletionStage<?> onText(
      WebSocket socket,
      CharSequence data,
      boolean last
    ) {
      try {
        if (
          frame.length() + data.length() > 65536
        ) throw new IllegalArgumentException();
        frame.append(data);
        if (last) {
          var event = json.readTree(frame.toString());
          frame.setLength(0);
          var header = event.path("header");
          String type = header.path("event").asText("");
          if (
            !taskId.equals(header.path("task_id").asText("")) &&
            !"task-failed".equals(type)
          ) {
            throw new IllegalArgumentException();
          }
          switch (type) {
            case "task-started" -> started.complete(null);
            case "result-generated" -> {
              var sentence = event
                .path("payload")
                .path("output")
                .path("sentence");
              if (audio == null && sentence.path("sentence_end").asBoolean(false)) {
                long id = sentence.path("sentence_id").asLong(sentences.size());
                sentences.put(id, sentence.path("text").asText(""));
              }
            }
            case "task-finished" -> result.complete(
              String.join("", sentences.values())
            );
            case "task-failed" -> fail(
              providerFailure(0, header.path("error_code").asText(""))
            );
            default -> {
              /* The provider may send additional events. */
            }
          }
        }
        socket.request(1);
      } catch (Exception e) {
        fail(new Failure("语音识别结果格式异常"));
        socket.abort();
      }
      return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
      fail(new Failure("语音识别连接中断"));
    }

    @Override
    public CompletionStage<?> onClose(
      WebSocket socket,
      int status,
      String reason
    ) {
      fail(new Failure("语音识别连接已关闭"));
      return null;
    }

    private void fail(Failure error) {
      started.completeExceptionally(error);
      result.completeExceptionally(error);
    }
  }

  private static Failure providerFailure(int status, String code) {
    if (
      code.equals("AllocationQuota.FreeTierOnly") ||
      code.contains("QuotaExhausted")
    ) {
      return new Failure("语音模型的免费额度已用完或到期");
    }
    if (status == 429 || code.startsWith("Throttling")) return new Failure(
      "语音服务调用过于频繁，请稍后重试"
    );
    if (
      status == 401 ||
      status == 403 ||
      code.equals("AccessDenied") ||
      code.equals("InvalidApiKey")
    ) {
      return new Failure(
        "当前业务空间无法调用语音模型，请检查模型权限及剩余额度"
      );
    }
    return new Failure("语音服务暂时不可用，请稍后重试");
  }

  static class Failure extends RuntimeException {

    Failure(String message) {
      super(message);
    }
  }
}
