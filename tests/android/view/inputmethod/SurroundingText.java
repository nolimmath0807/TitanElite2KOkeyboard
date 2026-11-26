// Tail 리플렉션 테스트에서 사용하는 최소 공개 SurroundingText 대역 클래스.
package android.view.inputmethod;

public final class SurroundingText {
    private final CharSequence text;
    private final int selectionStart;
    private final int selectionEnd;
    private final int offset;

    public SurroundingText(CharSequence text, int selectionStart, int selectionEnd, int offset) {
        this.text = text;
        this.selectionStart = selectionStart;
        this.selectionEnd = selectionEnd;
        this.offset = offset;
    }

    public CharSequence getText() {
        return text;
    }

    public int getSelectionStart() {
        return selectionStart;
    }

    public int getSelectionEnd() {
        return selectionEnd;
    }

    public int getOffset() {
        return offset;
    }
}
