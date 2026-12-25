package specialgomoku.rule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GomokuGameTest {

	private static final int A = 0;
	private static final int B = 1;

	@ParameterizedTest(name = "{0}")
	@CsvSource({
			"가로, 3, 5, 1, 0",
			"세로, 5, 3, 0, 1",
			"오른쪽 아래 대각선, 2, 2, 1, 1",
			"오른쪽 위 대각선, 2, 9, 1, -1",
			"가로 끝, 10, 14, 1, 0",
			"세로 끝, 14, 10, 0, 1",
			"왼쪽 위 모서리 대각선, 0, 0, 1, 1",
			"왼쪽 아래 모서리 대각선, 0, 14, 1, -1"
	})
	void 다섯_개를_이으면_이긴다(String name, int x, int y, int dx, int dy) {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		for (int i = 0; i < 4; i++) {
			game.place(A, x + dx * i, y + dy * i, false);
			game.place(B, i * 2, 7 + (y < 7 ? 5 : -6), false);
		}
		assertFalse(game.isFinished());

		game.place(A, x + dx * 4, y + dy * 4, false);

		assertEquals(new GameResult(A, EndReason.FIVE), game.result());
		assertEquals(5, game.winningStones().size());
		assertTrue(game.winningStones().contains(new Point(x, y)));
	}

	@Test
	void 가운데를_채워_여섯_개_이상이_되어도_이긴다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		int[] xs = {0, 1, 2, 4, 5, 6};
		for (int i = 0; i < xs.length; i++) {
			game.place(A, xs[i], 0, false);
			game.place(B, i * 2, 10, false);
		}

		game.place(A, 3, 0, false);

		assertEquals(new GameResult(A, EndReason.FIVE), game.result());
		assertEquals(7, game.winningStones().size());
	}

	@Test
	void 네_개나_상대_돌이_낀_줄로는_이기지_못한다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		play(game, false, 0, 0, 4, 0, 1, 0, 0, 5, 2, 0, 0, 7, 3, 0, 0, 9, 5, 0);
		assertFalse(game.isFinished());
	}

	@Test
	void 후공도_똑같이_이길_수_있다() {
		GomokuGame game = new GomokuGame(11, WinMode.AUTO, B);
		play(game, false, 0, 10, 0, 0, 2, 10, 1, 0, 4, 10, 2, 0, 6, 10, 3, 0, 8, 10, 4, 0);
		assertEquals(new GameResult(A, EndReason.FIVE), game.result());
	}

	@Test
	void 선언하고_다섯_개를_만들면_이긴다() {
		GomokuGame game = fourInRow(WinMode.DECLARE);
		game.place(A, 4, 0, true);
		assertEquals(new GameResult(A, EndReason.DECLARED), game.result());
	}

	@Test
	void 선언했는데_다섯_개가_아니면_진다() {
		GomokuGame game = fourInRow(WinMode.DECLARE);
		game.place(A, 9, 9, true);
		assertEquals(new GameResult(B, EndReason.WRONG_DECLARATION), game.result());
		assertTrue(game.winningStones().isEmpty());
	}

	@Test
	void 선언하지_않은_다섯_개는_게임이_계속되고_다음_선언으로_이길_수_있다() {
		GomokuGame game = fourInRow(WinMode.DECLARE);
		game.place(A, 4, 0, false);
		assertFalse(game.isFinished());
		assertNull(game.result());

		game.place(B, 8, 10, false);
		game.place(A, 5, 0, true);
		assertEquals(new GameResult(A, EndReason.DECLARED), game.result());
	}

	@Test
	void 이미_만든_다섯_개와_상관없는_자리에_선언하면_진다() {
		GomokuGame game = fourInRow(WinMode.DECLARE);
		game.place(A, 4, 0, false);
		game.place(B, 8, 10, false);
		game.place(A, 9, 9, true);
		assertEquals(new GameResult(B, EndReason.WRONG_DECLARATION), game.result());
		assertEquals(5, game.winningStones().size());
	}

	@Test
	void 둘_수_없는_자리에_선언하면_지지_않고_다시_둘_수_있다() {
		GomokuGame game = fourInRow(WinMode.DECLARE);
		assertThrows(IllegalMoveException.class, () -> game.place(A, 0, 10, true));
		assertFalse(game.isFinished());
		assertEquals(A, game.turn());
	}

	@Test
	void 자동_판정에서는_선언할_수_없다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		assertThrows(IllegalMoveException.class, () -> game.place(A, 0, 0, true));
	}

	@Test
	void 판이_가득_차면_무승부다() {
		GomokuGame game = new GomokuGame(11, WinMode.AUTO, A);
		fillWithoutFive(game);
		assertEquals(new GameResult(null, EndReason.DRAW), game.result());
		assertEquals(121, game.moves().size());
		assertTrue(game.winningStones().isEmpty());
	}

	@Test
	void 차례가_아니거나_돌이_있거나_판_밖이면_둘_수_없다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		assertThrows(IllegalMoveException.class, () -> game.place(B, 0, 0, false));
		assertThrows(IllegalMoveException.class, () -> game.place(A, -1, 0, false));
		assertThrows(IllegalMoveException.class, () -> game.place(A, 0, 15, false));
		game.place(A, 0, 0, false);
		assertThrows(IllegalMoveException.class, () -> game.place(B, 0, 0, false));
		assertEquals(B, game.turn());
		assertEquals(Set.of(new Point(0, 0)), Set.copyOf(game.stones()));
	}

	@Test
	void 기권하면_상대가_이기고_더_둘_수_없다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		game.resign(B);
		assertEquals(new GameResult(A, EndReason.RESIGN), game.result());
		assertThrows(IllegalMoveException.class, () -> game.place(A, 0, 0, false));
	}

	@Test
	@DisplayName("돌 목록은 둔 순서가 아니라 위치 순서라서 주인을 추측할 수 없다")
	void 돌_목록은_위치_순서다() {
		GomokuGame game = new GomokuGame(15, WinMode.AUTO, A);
		play(game, false, 5, 5, 1, 1, 9, 0);
		assertEquals(java.util.List.of(new Point(9, 0), new Point(1, 1), new Point(5, 5)), game.stones());
	}

	/** A가 (0,0)~(3,0)에 네 개를 놓고 A 차례인 상태 */
	private static GomokuGame fourInRow(WinMode mode) {
		GomokuGame game = new GomokuGame(15, mode, A);
		for (int i = 0; i < 4; i++) {
			game.place(A, i, 0, false);
			game.place(B, i * 2, 10, false);
		}
		return game;
	}

	private static void play(GomokuGame game, boolean declare, int... xy) {
		for (int i = 0; i < xy.length; i += 2) {
			game.place(game.turn(), xy[i], xy[i + 1], declare);
		}
	}

	/** 줄마다 두 칸씩 밀리는 AABB 무늬로 채워 어느 방향으로도 다섯 개가 이어지지 않게 한다. */
	private static void fillWithoutFive(GomokuGame game) {
		java.util.Deque<Point> a = new java.util.ArrayDeque<>();
		java.util.Deque<Point> b = new java.util.ArrayDeque<>();
		for (int y = 0; y < 11; y++) {
			for (int x = 0; x < 11; x++) {
				((x + 2 * y) % 4 < 2 ? a : b).add(new Point(x, y));
			}
		}
		assertEquals(61, a.size());
		assertEquals(60, b.size());
		while (!game.isFinished()) {
			Point p = (game.turn() == A ? a : b).pop();
			game.place(game.turn(), p.x(), p.y(), false);
		}
	}
}
