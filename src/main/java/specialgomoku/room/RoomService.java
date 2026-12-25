package specialgomoku.room;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import specialgomoku.room.Messages.Joined;
import specialgomoku.room.Messages.Me;
import specialgomoku.room.Messages.Opponent;
import specialgomoku.room.Messages.Outcome;
import specialgomoku.room.Messages.OwnedStone;
import specialgomoku.room.Messages.Phase;
import specialgomoku.room.Messages.Replaced;
import specialgomoku.room.Messages.Result;
import specialgomoku.room.Messages.State;
import specialgomoku.room.Room.Player;
import specialgomoku.rule.GameResult;
import specialgomoku.rule.GomokuGame;

/** 방 만들기, 들어가기, 재접속, 시간 초과를 맡는다. 모든 정보는 메모리에만 있다. */
@Service
public class RoomService {

	static final Duration RECONNECT_GRACE = Duration.ofSeconds(60);
	static final Duration EMPTY_ROOM_TTL = Duration.ofMinutes(10);
	private static final int NICKNAME_MAX = 10;
	/** 공백과 제어 문자, 그리고 글자로 분류되지만 화면에는 빈칸으로 보이는 문자(한글 채움 문자 등) */
	private static final Pattern INVISIBLE = Pattern.compile("[\\p{Z}\\p{C}\\s\\u3164\\u115F\\u1160\\uFFA0\\u2800]+");
	private static final int FIRST_ID = 1000;
	private static final int ID_COUNT = 9000;

	private record Seat(Room room, int index) {
	}

	private final Map<String, Room> rooms = new ConcurrentHashMap<>();
	private final Map<Connection, Seat> seats = new ConcurrentHashMap<>();
	private final Clock clock;

	@Autowired
	public RoomService() {
		this(Clock.systemUTC());
	}

	RoomService(Clock clock) {
		this.clock = clock;
	}

	public void create(Connection connection, String nickname, int size) {
		requireNoSeat(connection);
		String name = validNickname(nickname);
		if (!GomokuGame.isValidSize(size)) {
			throw new RoomException("INVALID", "판 크기를 골라 주세요.");
		}
		Room room = register(size);
		synchronized (room) {
			sit(room, name, connection);
		}
	}

	public void join(Connection connection, String nickname, String roomId) {
		requireNoSeat(connection);
		String name = validNickname(nickname);
		Room room = find(roomId);
		synchronized (room) {
			if (room.deleted) {
				throw notFound();
			}
			if (room.players.size() == 2) {
				throw new RoomException("ROOM_FULL", "이미 두 명이 있는 방입니다.");
			}
			sit(room, name, connection);
		}
	}

	/** 새로고침하거나 연결이 끊겼던 사람을 원래 자리로 돌려보낸다. */
	public void resume(Connection connection, String roomId, String token) {
		requireNoSeat(connection);
		Room room = find(roomId);
		synchronized (room) {
			if (room.deleted) {
				throw notFound();
			}
			for (int i = 0; i < room.players.size(); i++) {
				Player player = room.players.get(i);
				if (!player.token.equals(token)) {
					continue;
				}
				Connection old = player.connection;
				if (old != null) {
					seats.remove(old);
					old.send(new Replaced());
					old.close();
				}
				player.connection = connection;
				player.disconnectedAt = null;
				room.emptySince = null;
				seats.put(connection, new Seat(room, i));
				startIfReady(room);
				broadcast(room);
				return;
			}
			throw new RoomException("SEAT_NOT_FOUND", "이 방에서 자리를 찾을 수 없습니다.");
		}
	}

	public void move(Connection connection, int x, int y, boolean declare) {
		Seat seat = seatOf(connection);
		synchronized (seat.room) {
			requireGame(seat.room).place(seat.index, x, y, declare);
			broadcast(seat.room);
		}
	}

	public void resign(Connection connection) {
		Seat seat = seatOf(connection);
		synchronized (seat.room) {
			requireGame(seat.room).resign(seat.index);
			broadcast(seat.room);
		}
	}

	public void rematch(Connection connection) {
		Seat seat = seatOf(connection);
		synchronized (seat.room) {
			if (!requireGame(seat.room).isFinished()) {
				throw new RoomException("INVALID", "아직 게임이 끝나지 않았습니다.");
			}
			seat.room.players.get(seat.index).rematch = true;
			startIfReady(seat.room);
			broadcast(seat.room);
		}
	}

	public void disconnected(Connection connection) {
		Seat seat = seats.remove(connection);
		if (seat == null) {
			return;
		}
		Room room = seat.room;
		synchronized (room) {
			Player player = room.players.get(seat.index);
			if (player.connection != connection) {
				return;
			}
			Instant now = clock.instant();
			player.connection = null;
			player.disconnectedAt = now;
			if (room.players.stream().allMatch(p -> p.connection == null)) {
				room.emptySince = now;
			}
			broadcast(room);
		}
	}

	/** 돌아오지 않은 플레이어를 지게 하고, 오래 비어 있는 방을 지운다. */
	@Scheduled(fixedDelay = 1000)
	void sweep() {
		Instant now = clock.instant();
		for (Room room : rooms.values()) {
			synchronized (room) {
				if (room.isPlaying()) {
					forfeitExpired(room, now);
				}
				if (room.emptySince != null && !now.isBefore(room.emptySince.plus(EMPTY_ROOM_TTL))) {
					room.deleted = true;
					rooms.remove(room.id);
				}
			}
		}
	}

	private void forfeitExpired(Room room, Instant now) {
		int loser = -1;
		for (int i = 0; i < room.players.size(); i++) {
			Instant since = room.players.get(i).disconnectedAt;
			if (since == null || now.isBefore(since.plus(RECONNECT_GRACE))) {
				continue;
			}
			// 둘 다 끊겼으면 먼저 끊긴 쪽이 진다.
			if (loser < 0 || since.isBefore(room.players.get(loser).disconnectedAt)) {
				loser = i;
			}
		}
		if (loser >= 0) {
			room.game.forfeitByDisconnect(loser);
			broadcast(room);
		}
	}

	private Room register(int size) {
		int start = ThreadLocalRandom.current().nextInt(ID_COUNT);
		for (int i = 0; i < ID_COUNT; i++) {
			String id = String.valueOf(FIRST_ID + (start + i) % ID_COUNT);
			Room room = new Room(id, size);
			if (rooms.putIfAbsent(id, room) == null) {
				return room;
			}
		}
		throw new RoomException("NO_ROOM", "지금은 방을 더 만들 수 없습니다. 잠시 뒤에 다시 시도해 주세요.");
	}

	private void sit(Room room, String nickname, Connection connection) {
		Player player = new Player(nickname, UUID.randomUUID().toString(), connection);
		room.players.add(player);
		room.emptySince = null;
		seats.put(connection, new Seat(room, room.players.size() - 1));
		connection.send(new Joined(room.id, player.token));
		startIfReady(room);
		broadcast(room);
	}

	/** 두 명이 모두 접속해 있고, 첫 판이거나 둘 다 "한 판 더"를 눌렀으면 시작한다. */
	private void startIfReady(Room room) {
		boolean bothHere = room.players.size() == 2
				&& room.players.stream().allMatch(p -> p.connection != null);
		boolean bothAgreed = room.game == null
				|| room.game.isFinished() && room.players.stream().allMatch(p -> p.rematch);
		if (bothHere && bothAgreed) {
			room.players.forEach(p -> p.rematch = false);
			room.game = new GomokuGame(room.size, ThreadLocalRandom.current().nextInt(2));
		}
	}

	private void broadcast(Room room) {
		for (int i = 0; i < room.players.size(); i++) {
			Connection connection = room.players.get(i).connection;
			if (connection != null) {
				connection.send(stateFor(room, i));
			}
		}
	}

	private State stateFor(Room room, int index) {
		GomokuGame game = room.game;
		Player me = room.players.get(index);
		Phase phase = game == null ? Phase.WAITING : game.isFinished() ? Phase.FINISHED : Phase.PLAYING;
		return new State("state", room.id, room.size, phase,
				new Me(me.nickname, me.rematch),
				room.players.size() == 2 ? opponentView(room, 1 - index) : null,
				phase == Phase.PLAYING && game.turn() == index,
				game == null ? List.of() : game.stones(),
				game == null ? null : game.lastPoint(),
				phase == Phase.FINISHED ? resultView(game, index) : null);
	}

	private Opponent opponentView(Room room, int index) {
		Player player = room.players.get(index);
		Long grace = null;
		if (room.isPlaying() && player.disconnectedAt != null) {
			Duration left = Duration.between(clock.instant(), player.disconnectedAt.plus(RECONNECT_GRACE));
			grace = Math.max(0, left.toSeconds());
		}
		return new Opponent(player.nickname, player.connection != null, grace, player.rematch);
	}

	private Result resultView(GomokuGame game, int index) {
		GameResult result = game.result();
		Outcome outcome = result.winner() == null ? Outcome.DRAW
				: result.winner() == index ? Outcome.WIN : Outcome.LOSE;
		List<OwnedStone> moves = game.moves().stream()
				.map(m -> new OwnedStone(m.point().x(), m.point().y(), m.player() == index))
				.toList();
		return new Result(outcome, result.reason(), moves, game.winningStones());
	}

	private Room find(String roomId) {
		Room room = roomId == null ? null : rooms.get(roomId.trim());
		if (room == null) {
			throw notFound();
		}
		return room;
	}

	private Seat seatOf(Connection connection) {
		Seat seat = seats.get(connection);
		if (seat == null) {
			throw new RoomException("INVALID", "먼저 방에 들어가 주세요.");
		}
		return seat;
	}

	private void requireNoSeat(Connection connection) {
		if (seats.containsKey(connection)) {
			throw new RoomException("INVALID", "이미 방에 들어와 있습니다.");
		}
	}

	private static GomokuGame requireGame(Room room) {
		if (room.game == null) {
			throw new RoomException("INVALID", "아직 게임이 시작되지 않았습니다.");
		}
		return room.game;
	}

	private static String validNickname(String nickname) {
		String name = nickname == null ? "" : nickname.strip();
		if (INVISIBLE.matcher(name).replaceAll("").isEmpty() || name.length() > NICKNAME_MAX) {
			throw new RoomException("INVALID", "닉네임을 1~" + NICKNAME_MAX + "자로 입력해 주세요.");
		}
		return name;
	}

	private static RoomException notFound() {
		return new RoomException("ROOM_NOT_FOUND", "없는 방 번호입니다. 번호를 다시 확인해 주세요.");
	}
}
