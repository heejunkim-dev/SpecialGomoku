package specialgomoku.web;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import specialgomoku.room.Connection;
import specialgomoku.room.RoomException;
import specialgomoku.room.RoomService;
import specialgomoku.rule.IllegalMoveException;
import specialgomoku.rule.WinMode;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 브라우저 메시지를 방 관리 코드로 넘기고, 응답이 없는 연결을 끊는다. */
@Component
class GameSocketHandler extends TextWebSocketHandler {

	private static final long SILENCE_LIMIT_NANOS = Duration.ofSeconds(25).toNanos();
	private static final int SEND_TIMEOUT_MS = 5_000;
	private static final int SEND_BUFFER_BYTES = 256 * 1024;

	/** 브라우저가 보내는 메시지. 종류에 따라 필요한 값만 들어 있다. */
	record Request(String type, String nickname, Integer size, WinMode mode, String room, String token,
			Integer x, Integer y, Boolean declare) {
	}

	record ErrorMessage(String type, String code, String message) {
	}

	private final RoomService rooms;
	private final JsonMapper json;
	private final Map<String, SocketConnection> connections = new ConcurrentHashMap<>();

	GameSocketHandler(RoomService rooms, JsonMapper json) {
		this.rooms = rooms;
		this.json = json;
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		connections.put(session.getId(), new SocketConnection(session));
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		SocketConnection connection = connections.get(session.getId());
		if (connection == null) {
			return;
		}
		connection.lastSeen = System.nanoTime();
		try {
			handle(connection, json.readValue(message.getPayload(), Request.class));
		} catch (RoomException e) {
			connection.send(new ErrorMessage("error", e.code(), e.getMessage()));
		} catch (IllegalMoveException e) {
			connection.send(new ErrorMessage("error", "ILLEGAL_MOVE", e.getMessage()));
		} catch (JacksonException e) {
			connection.send(badRequest());
		}
	}

	private void handle(SocketConnection connection, Request r) {
		if (r == null || r.type() == null) {
			connection.send(badRequest());
			return;
		}
		switch (r.type()) {
			case "pong" -> {
				// lastSeen만 갱신하면 된다.
			}
			case "create" -> rooms.create(connection, r.nickname(), r.size() == null ? 0 : r.size(), r.mode());
			case "join" -> rooms.join(connection, r.nickname(), r.room());
			case "resume" -> rooms.resume(connection, r.room(), r.token());
			case "move" -> {
				if (r.x() == null || r.y() == null) {
					connection.send(badRequest());
				} else {
					rooms.move(connection, r.x(), r.y(), Boolean.TRUE.equals(r.declare()));
				}
			}
			case "resign" -> rooms.resign(connection);
			case "rematch" -> rooms.rematch(connection);
			default -> connection.send(badRequest());
		}
	}

	private static ErrorMessage badRequest() {
		return new ErrorMessage("error", "INVALID", "잘못된 요청입니다.");
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		drop(session.getId());
	}

	private void drop(String sessionId) {
		SocketConnection connection = connections.remove(sessionId);
		if (connection != null) {
			rooms.disconnected(connection);
		}
	}

	/** 와이파이가 꺼진 것처럼 끊겼다는 신호 없이 사라진 연결도 찾아낸다. */
	@Scheduled(fixedDelay = 10_000)
	void ping() {
		long now = System.nanoTime();
		connections.forEach((id, connection) -> {
			if (now - connection.lastSeen > SILENCE_LIMIT_NANOS) {
				drop(id);
				connection.close();
			} else {
				connection.send(Map.of("type", "ping"));
			}
		});
	}

	private class SocketConnection implements Connection {

		private final WebSocketSession session;
		private volatile long lastSeen = System.nanoTime();

		SocketConnection(WebSocketSession session) {
			this.session = new ConcurrentWebSocketSessionDecorator(session, SEND_TIMEOUT_MS, SEND_BUFFER_BYTES);
		}

		@Override
		public void send(Object message) {
			try {
				if (session.isOpen()) {
					session.sendMessage(new TextMessage(json.writeValueAsString(message)));
				}
			} catch (Exception e) {
				// 보내지 못한 연결은 닫는다. 브라우저가 다시 접속하면 최신 상태를 받는다.
				close();
			}
		}

		@Override
		public void close() {
			try {
				session.close();
			} catch (Exception ignored) {
				// 이미 끊긴 연결이다.
			}
		}
	}
}
