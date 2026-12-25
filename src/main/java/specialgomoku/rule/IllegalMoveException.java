package specialgomoku.rule;

/** 규칙에 맞지 않는 착수. 메시지는 사용자에게 그대로 보여준다. */
public class IllegalMoveException extends RuntimeException {

	public IllegalMoveException(String message) {
		super(message);
	}
}
