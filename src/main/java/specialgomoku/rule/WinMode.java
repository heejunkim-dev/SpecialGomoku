package specialgomoku.rule;

/** 승리 판정 방식 */
public enum WinMode {
	/** 5개 이상 이어지는 순간 승리 */
	AUTO,
	/** "오목!"을 선언하고 둔 수로만 승리. 틀리면 패배 */
	DECLARE
}
