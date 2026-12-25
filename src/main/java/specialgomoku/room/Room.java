package specialgomoku.room;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import specialgomoku.rule.GomokuGame;
import specialgomoku.rule.WinMode;

/** 방 하나의 상태. RoomService가 이 객체를 잠근 채로만 읽고 쓴다. */
class Room {

	static class Player {
		final String nickname;
		final String token;
		/** 끊겨 있으면 null */
		Connection connection;
		Instant disconnectedAt;
		boolean rematch;

		Player(String nickname, String token, Connection connection) {
			this.nickname = nickname;
			this.token = token;
			this.connection = connection;
		}
	}

	final String id;
	final int size;
	final WinMode mode;
	final List<Player> players = new ArrayList<>(2);
	/** 아직 시작하지 않았으면 null */
	GomokuGame game;
	/** 누군가 접속해 있으면 null */
	Instant emptySince;
	boolean deleted;

	Room(String id, int size, WinMode mode) {
		this.id = id;
		this.size = size;
		this.mode = mode;
	}

	boolean isPlaying() {
		return game != null && !game.isFinished();
	}
}
