package specialgomoku.rule;

/** @param winner 이긴 플레이어 번호(0 또는 1). 무승부면 null */
public record GameResult(Integer winner, EndReason reason) {
}
