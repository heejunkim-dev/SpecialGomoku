package specialgomoku.room;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import specialgomoku.room.Messages.Joined;
import specialgomoku.room.Messages.Outcome;
import specialgomoku.room.Messages.Phase;
import specialgomoku.room.Messages.State;
import specialgomoku.rule.EndReason;
import specialgomoku.rule.IllegalMoveException;

class RoomServiceTest {

	private final TestClock clock = new TestClock();
	private final RoomService service = new RoomService(clock);
	private final TestConnection a = new TestConnection();
	private final TestConnection b = new TestConnection();

	@Test
	void 두_명이_모이면_한_명만_자기_차례로_시작한다() {
		service.create(a, " 가 ", 13);
		assertTrue(a.joined().room().matches("\\d{4}"));
		assertEquals(Phase.WAITING, a.state().phase());

		service.join(b, "나", a.joined().room());

		assertEquals(Phase.PLAYING, a.state().phase());
		assertEquals(13, b.state().size());
		assertEquals("가", b.state().opponent().nickname());
		assertNotEquals(a.state().myTurn(), b.state().myTurn());
	}

	@Test
	void 방_번호는_겹치지_않는다() {
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < 9000; i++) {
			TestConnection c = new TestConnection();
			service.create(c, "가", 15);
			assertTrue(ids.add(c.joined().room()));
		}
		assertEquals("NO_ROOM", codeOf(() -> service.create(a, "가", 15)));
	}

	@Test
	void 없는_방과_꽉_찬_방은_이유를_알려준다() {
		assertEquals("ROOM_NOT_FOUND", codeOf(() -> service.join(a, "가", "0000")));
		start();
		assertEquals("ROOM_FULL",
				codeOf(() -> service.join(new TestConnection(), "다", a.joined().room())));
	}

	@Test
	void 빈칸으로_보이는_닉네임은_거절한다() {
		for (String blank : new String[] {null, "", "   ", "\u3000", "\u3164\u3164", "\u200B", "\u2800 "}) {
			assertEquals("INVALID", codeOf(() -> service.create(a, blank, 15)));
		}
		assertEquals("INVALID", codeOf(() -> service.create(a, "열한글자나되는긴닉네임", 15)));
	}

	@Test
	void 게임_중에는_돌_주인을_보내지_않고_끝나면_보낸다() {
		start();
		move(5, 5);
		move(0, 0);
		assertNull(a.state().result());
		assertNull(b.state().result());
		assertEquals(a.state().stones(), b.state().stones());

		service.resign(a);

		assertEquals(Outcome.LOSE, a.state().result().outcome());
		assertEquals(Outcome.WIN, b.state().result().outcome());
		assertEquals(2, a.state().result().moves().size());
		assertNotEquals(a.state().result().moves().get(0).mine(), b.state().result().moves().get(0).mine());
	}

	@Test
	void 상대_차례에는_둘_수_없다() {
		start();
		TestConnection waiting = a.state().myTurn() ? b : a;
		assertThrows(IllegalMoveException.class, () -> service.move(waiting, 0, 0, false));
	}

	@Test
	void 육십초_안에_돌아오면_자기_자리에서_이어간다() {
		start();
		move(7, 7);
		boolean myTurn = a.state().myTurn();
		service.disconnected(a);
		assertFalse(b.state().opponent().connected());
		assertEquals(60, b.state().opponent().graceSeconds());

		clock.advance(Duration.ofSeconds(59));
		service.sweep();
		TestConnection again = new TestConnection();
		service.resume(again, a.joined().room(), a.joined().token());
		clock.advance(Duration.ofSeconds(30));
		service.sweep();

		assertEquals(Phase.PLAYING, again.state().phase());
		assertEquals(myTurn, again.state().myTurn());
		assertEquals(1, again.state().stones().size());
		assertTrue(b.state().opponent().connected());
	}

	@Test
	void 육십초가_지나면_상대가_이긴다() {
		start();
		service.disconnected(a);
		clock.advance(Duration.ofSeconds(60));
		service.sweep();
		assertEquals(Outcome.WIN, b.state().result().outcome());
		assertEquals(EndReason.DISCONNECT, b.state().result().reason());
	}

	@Test
	void 새_창이_자리를_이어받은_뒤_옛_연결이_끊겨도_영향이_없다() {
		start();
		TestConnection again = new TestConnection();
		service.resume(again, a.joined().room(), a.joined().token());
		service.disconnected(a);
		assertTrue(a.closed);
		assertTrue(b.state().opponent().connected());
	}

	@Test
	void 다른_사람의_토큰으로는_자리에_앉을_수_없다() {
		start();
		assertEquals("SEAT_NOT_FOUND",
				codeOf(() -> service.resume(new TestConnection(), a.joined().room(), "wrong")));
	}

	@Test
	void 둘_다_한_판_더를_눌러야_같은_방에서_다시_시작한다() {
		start();
		move(3, 3);
		service.resign(a);
		service.rematch(a);
		assertEquals(Phase.FINISHED, b.state().phase());
		assertTrue(b.state().opponent().rematch());

		service.rematch(b);

		assertEquals(Phase.PLAYING, a.state().phase());
		assertEquals(a.joined().room(), a.state().room());
		assertTrue(a.state().stones().isEmpty());
		assertNull(a.state().result());
		assertFalse(a.state().me().rematch());
	}

	@Test
	void 아무도_없는_방은_십분_뒤_지운다() {
		service.create(a, "가", 15);
		String room = a.joined().room();
		service.disconnected(a);
		clock.advance(Duration.ofMinutes(10).minusSeconds(1));
		service.sweep();
		TestConnection again = new TestConnection();
		service.resume(again, room, a.joined().token());
		assertNotNull(again.state());

		clock.advance(Duration.ofMinutes(20));
		service.sweep();
		service.disconnected(again);
		clock.advance(Duration.ofMinutes(10));
		service.sweep();
		assertEquals("ROOM_NOT_FOUND", codeOf(() -> service.join(b, "나", room)));
	}

	@Test
	void 방장이_잠깐_자리를_비웠으면_돌아왔을_때_시작한다() {
		service.create(a, "가", 15);
		service.disconnected(a);
		service.join(b, "나", a.joined().room());
		assertEquals(Phase.WAITING, b.state().phase());

		service.resume(new TestConnection(), a.joined().room(), a.joined().token());
		assertEquals(Phase.PLAYING, b.state().phase());
	}

	private void start() {
		service.create(a, "가", 15);
		service.join(b, "나", a.joined().room());
	}

	private void move(int x, int y) {
		service.move(a.state().myTurn() ? a : b, x, y, false);
	}

	private static String codeOf(Runnable action) {
		return assertThrows(RoomException.class, action::run).code();
	}

	private static class TestConnection implements Connection {
		final List<Object> sent = new ArrayList<>();
		boolean closed;

		@Override
		public void send(Object message) {
			sent.add(message);
		}

		@Override
		public void close() {
			closed = true;
		}

		Joined joined() {
			return last(Joined.class);
		}

		State state() {
			return last(State.class);
		}

		private <T> T last(Class<T> type) {
			return sent.stream().filter(type::isInstance).map(type::cast).reduce((x, y) -> y).orElseThrow();
		}
	}

	private static class TestClock extends Clock {
		private Instant now = Instant.parse("2026-01-01T00:00:00Z");

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}
