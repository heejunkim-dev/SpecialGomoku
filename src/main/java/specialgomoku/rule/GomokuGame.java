package specialgomoku.rule;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 자유오목 한 판의 규칙. 통신이나 화면은 전혀 모른다.
 * 플레이어는 0과 1로 구분하며, 금수는 없다.
 */
public class GomokuGame {

	private static final Set<Integer> SIZES = Set.of(11, 13, 15);
	private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
	private static final int GOAL = 5;

	private final int size;
	private final WinMode mode;
	private final Integer[][] board;
	private final List<Move> moves = new ArrayList<>();
	private int turn;
	private GameResult result;

	public GomokuGame(int size, WinMode mode, int firstPlayer) {
		if (!isValidSize(size)) {
			throw new IllegalArgumentException("지원하지 않는 판 크기: " + size);
		}
		this.size = size;
		this.mode = mode;
		this.board = new Integer[size][size];
		this.turn = firstPlayer;
	}

	public static boolean isValidSize(int size) {
		return SIZES.contains(size);
	}

	/** @param declare "오목!"을 선언하고 두는 수인지 */
	public void place(int player, int x, int y, boolean declare) {
		requirePlaying();
		if (player != turn) {
			throw new IllegalMoveException("지금은 상대 차례입니다.");
		}
		if (!isInside(x, y)) {
			throw new IllegalMoveException("판 밖에는 둘 수 없습니다.");
		}
		if (board[y][x] != null) {
			throw new IllegalMoveException("이미 돌이 있는 자리입니다.");
		}
		if (declare && mode != WinMode.DECLARE) {
			throw new IllegalMoveException("이 방은 자동 판정이라 선언할 수 없습니다.");
		}

		board[y][x] = player;
		moves.add(new Move(player, new Point(x, y)));

		boolean five = !linesThrough(x, y).isEmpty();
		if (declare) {
			result = five
					? new GameResult(player, EndReason.DECLARED)
					: new GameResult(opponentOf(player), EndReason.WRONG_DECLARATION);
		} else if (five && mode == WinMode.AUTO) {
			result = new GameResult(player, EndReason.FIVE);
		} else if (moves.size() == size * size) {
			result = new GameResult(null, EndReason.DRAW);
		} else {
			turn = opponentOf(player);
		}
	}

	public void resign(int player) {
		requirePlaying();
		result = new GameResult(opponentOf(player), EndReason.RESIGN);
	}

	/** 연결이 끊긴 채 돌아오지 않은 플레이어를 지게 한다. */
	public void forfeitByDisconnect(int player) {
		requirePlaying();
		result = new GameResult(opponentOf(player), EndReason.DISCONNECT);
	}

	public boolean isFinished() {
		return result != null;
	}

	/** 진행 중이면 null */
	public GameResult result() {
		return result;
	}

	public int turn() {
		return turn;
	}

	public int size() {
		return size;
	}

	/** 둔 순서대로의 기록. 주인을 알 수 있으므로 게임이 끝난 뒤에만 공개해야 한다. */
	public List<Move> moves() {
		return List.copyOf(moves);
	}

	public Point lastPoint() {
		return moves.isEmpty() ? null : moves.get(moves.size() - 1).point();
	}

	/** 돌이 놓인 자리. 순서로 주인을 추측할 수 없도록 위치 순서로 돌려준다. */
	public List<Point> stones() {
		List<Point> stones = new ArrayList<>();
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				if (board[y][x] != null) {
					stones.add(new Point(x, y));
				}
			}
		}
		return stones;
	}

	/** 5개 이상 이어진 모든 돌. 주인을 알 수 있으므로 게임이 끝난 뒤에만 공개해야 한다. */
	public Set<Point> winningStones() {
		Set<Point> winning = new LinkedHashSet<>();
		for (Point p : stones()) {
			winning.addAll(linesThrough(p.x(), p.y()));
		}
		return winning;
	}

	/** (x, y)의 돌을 지나는 줄 가운데 같은 주인의 돌이 5개 이상 이어진 것들 */
	private Set<Point> linesThrough(int x, int y) {
		Set<Point> found = new LinkedHashSet<>();
		Integer owner = board[y][x];
		for (int[] d : DIRECTIONS) {
			int sx = x;
			int sy = y;
			while (isOwnedBy(owner, sx - d[0], sy - d[1])) {
				sx -= d[0];
				sy -= d[1];
			}
			List<Point> line = new ArrayList<>();
			for (int cx = sx, cy = sy; isOwnedBy(owner, cx, cy); cx += d[0], cy += d[1]) {
				line.add(new Point(cx, cy));
			}
			if (line.size() >= GOAL) {
				found.addAll(line);
			}
		}
		return found;
	}

	private boolean isOwnedBy(Integer owner, int x, int y) {
		return isInside(x, y) && owner.equals(board[y][x]);
	}

	private boolean isInside(int x, int y) {
		return x >= 0 && y >= 0 && x < size && y < size;
	}

	private void requirePlaying() {
		if (isFinished()) {
			throw new IllegalMoveException("이미 끝난 게임입니다.");
		}
	}

	private static int opponentOf(int player) {
		return 1 - player;
	}
}
