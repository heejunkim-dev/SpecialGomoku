package specialgomoku.room;

/** 요청을 처리할 수 없는 이유. 메시지는 사용자에게 그대로 보여준다. */
public class RoomException extends RuntimeException {

	private final String code;

	public RoomException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}
}
