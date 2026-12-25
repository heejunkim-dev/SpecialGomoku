package specialgomoku.room;

/** 브라우저 하나와의 연결. 방 관리 코드가 WebSocket을 몰라도 되게 한다. */
public interface Connection {

	/** 전송에 실패해도 예외를 던지지 않는다. */
	void send(Object message);

	void close();
}
