package specialgomoku.room;

import java.util.Collection;
import java.util.List;
import specialgomoku.rule.EndReason;
import specialgomoku.rule.Point;
import specialgomoku.rule.WinMode;

/** 서버가 브라우저로 보내는 메시지 */
public final class Messages {

	private Messages() {
	}

	/** 자리를 얻었을 때 한 번 보낸다. token은 새로고침 뒤 자기 자리로 돌아올 때 쓴다. */
	public record Joined(String type, String room, String token) {
		Joined(String room, String token) {
			this("joined", room, token);
		}
	}

	/** 같은 자리로 다른 창이 들어와서 이 연결은 더 쓰지 않는다. */
	public record Replaced(String type) {
		Replaced() {
			this("replaced");
		}
	}

	public enum Phase { WAITING, PLAYING, FINISHED }

	/**
	 * 받는 사람 기준의 현재 상태.
	 * 게임 중에는 result가 null이고, 돌 주인을 알 수 있는 값은 result에만 들어 있다.
	 */
	public record State(String type, String room, int size, WinMode mode, Phase phase, Me me, Opponent opponent,
			boolean myTurn, List<Point> stones, Point last, Result result) {
	}

	public record Me(String nickname, boolean rematch) {
	}

	/** @param graceSeconds 연결이 끊긴 상대를 더 기다릴 시간. 기다리는 중이 아니면 null */
	public record Opponent(String nickname, boolean connected, Long graceSeconds, boolean rematch) {
	}

	public enum Outcome { WIN, LOSE, DRAW }

	/** @param moves 둔 순서대로의 기록 */
	public record Result(Outcome outcome, EndReason reason, List<OwnedStone> moves, Collection<Point> winningStones) {
	}

	public record OwnedStone(int x, int y, boolean mine) {
	}
}
