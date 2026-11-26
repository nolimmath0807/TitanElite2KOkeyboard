// Tail 리플렉션 테스트에서 사용하는 최소 공개 InputConnection 인터페이스.
package android.view.inputmethod;

public interface InputConnection {
    boolean beginBatchEdit();
    boolean endBatchEdit();
    boolean commitText(CharSequence text, int newCursorPosition);
    boolean setComposingText(CharSequence text, int newCursorPosition);
    boolean finishComposingText();
    CharSequence getTextBeforeCursor(int n, int flags);

    default SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
        return null;
    }

    default boolean setComposingRegion(int start, int end) {
        return false;
    }
}
