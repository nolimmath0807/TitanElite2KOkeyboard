// jc 패키지 외부의 비공개 InputConnection 목 3종과 상태 검사 도구를 제공한다.
package extmock;

import android.view.inputmethod.InputConnection;
import java.util.ArrayList;
import java.util.List;

public final class NonPublicMocks {
    private NonPublicMocks() {
    }

    // 안드로이드 인터페이스가 아닌 일반 공개 인터페이스 리플렉션 경로 검증용 인터페이스다.
    public interface PublicIcLike {
        boolean beginBatchEdit();
        boolean endBatchEdit();
        boolean commitText(CharSequence text, int newCursorPosition);
        boolean setComposingText(CharSequence text, int newCursorPosition);
        boolean finishComposingText();
        CharSequence getTextBeforeCursor(int n, int flags);
    }

    // 조합 스팬과 커서 위치를 함께 추적하는 내부 편집 버퍼다.
    static final class SpanBuffer {
        final StringBuilder buf = new StringBuilder();
        int cursor = 0;
        int compStart = -1;
        int compEnd = -1;
        final List<String> calls = new ArrayList<>();
        boolean failCommit = false;
        boolean failSetComposing = false;
        boolean failFinishComposing = false;

        boolean beginBatchEdit() {
            calls.add("beginBatchEdit");
            return true;
        }

        boolean endBatchEdit() {
            calls.add("endBatchEdit");
            return true;
        }

        boolean setComposingText(CharSequence text, int newCursorPosition) {
            String s = text == null ? "" : text.toString();
            calls.add("setComposingText:" + s);
            if (failSetComposing) {
                return false;
            }
            if (compStart >= 0) {
                buf.replace(compStart, compEnd, s);
                if (s.isEmpty()) {
                    cursor = compStart;
                    compStart = -1;
                    compEnd = -1;
                } else {
                    compEnd = compStart + s.length();
                    cursor = compEnd;
                }
            } else {
                buf.insert(cursor, s);
                if (!s.isEmpty()) {
                    compStart = cursor;
                    compEnd = cursor + s.length();
                    cursor = compEnd;
                }
            }
            return true;
        }

        boolean commitText(CharSequence text, int newCursorPosition) {
            String s = text == null ? "" : text.toString();
            calls.add("commitText:" + s);
            if (failCommit) {
                return false;
            }
            if (compStart >= 0) {
                buf.replace(compStart, compEnd, s);
                cursor = compStart + s.length();
                compStart = -1;
                compEnd = -1;
            } else {
                buf.insert(cursor, s);
                cursor += s.length();
            }
            return true;
        }

        boolean finishComposingText() {
            calls.add("finishComposingText");
            if (failFinishComposing) {
                return false;
            }
            compStart = -1;
            compEnd = -1;
            return true;
        }

        CharSequence getTextBeforeCursor(int n, int flags) {
            if (n <= 0 || cursor <= 0) {
                return "";
            }
            return buf.substring(Math.max(0, cursor - n), cursor);
        }

        // 기존 조합 스팬을 종료하지 않고 커서 위치에 외부 텍스트를 삽입한다.
        void externalInsertKeepSpan(String s) {
            String safe = s == null ? "" : s;
            buf.insert(cursor, safe);
            if (compStart >= 0 && cursor <= compStart) {
                compStart += safe.length();
                compEnd += safe.length();
            } else if (compStart >= 0 && cursor < compEnd) {
                compEnd += safe.length();
            }
            cursor += safe.length();
        }

        // 조합 스팬을 유지한 채 커서 위치만 이동한다.
        void moveCursor(int pos) {
            cursor = Math.max(0, Math.min(pos, buf.length()));
        }

        // 조합을 종료한 뒤 커서 위치에 외부 텍스트를 삽입한다.
        void externalInject(String s) {
            String safe = s == null ? "" : s;
            finishComposingText();
            buf.insert(cursor, safe);
            cursor += safe.length();
        }

        String text() {
            return buf.toString();
        }

        String composingText() {
            if (compStart < 0 || compEnd < compStart || compEnd > buf.length()) {
                return "";
            }
            return buf.substring(compStart, compEnd);
        }
    }

    // 비공개 InputConnection 목의 내부 버퍼와 호출 기록을 검사하고 제어하는 도구다.
    public static final class Probe {
        private final SpanBuffer buffer;

        Probe(SpanBuffer buffer) {
            this.buffer = buffer;
        }

        public String text() {
            return buffer.text();
        }

        public String composingText() {
            return buffer.composingText();
        }

        public int cursor() {
            return buffer.cursor;
        }

        public List<String> calls() {
            return new ArrayList<>(buffer.calls);
        }

        public void clearCalls() {
            buffer.calls.clear();
        }

        public void setFailCommit(boolean fail) {
            buffer.failCommit = fail;
        }

        public void setFailSetComposing(boolean fail) {
            buffer.failSetComposing = fail;
        }

        public void setFailFinishComposing(boolean fail) {
            buffer.failFinishComposing = fail;
        }

        public void moveCursor(int pos) {
            buffer.moveCursor(pos);
        }

        public void externalInsertKeepSpan(String s) {
            buffer.externalInsertKeepSpan(s);
        }

        public void externalInject(String s) {
            buffer.externalInject(s);
        }
    }

    // 비공개 InputConnection 목 인스턴스와 해당 Probe를 함께 묶는 컨테이너다.
    public static final class Bundle {
        public final Object ic;
        public final Probe probe;

        Bundle(Object ic, Probe probe) {
            this.ic = ic;
            this.probe = probe;
        }
    }

    // android.view.inputmethod.InputConnection 공개 인터페이스를 구현하는 비공개 목이다.
    static final class PackagePrivateAndroidIc implements InputConnection {
        private final SpanBuffer buffer;

        PackagePrivateAndroidIc(SpanBuffer buffer) {
            this.buffer = buffer;
        }

        @Override
        public boolean beginBatchEdit() {
            return buffer.beginBatchEdit();
        }

        @Override
        public boolean endBatchEdit() {
            return buffer.endBatchEdit();
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            return buffer.commitText(text, newCursorPosition);
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            return buffer.setComposingText(text, newCursorPosition);
        }

        @Override
        public boolean finishComposingText() {
            return buffer.finishComposingText();
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            return buffer.getTextBeforeCursor(n, flags);
        }
    }

    // 일반 공개 인터페이스 PublicIcLike를 구현하는 비공개 목이다.
    static final class PackagePrivateCustomIc implements PublicIcLike {
        private final SpanBuffer buffer;

        PackagePrivateCustomIc(SpanBuffer buffer) {
            this.buffer = buffer;
        }

        @Override
        public boolean beginBatchEdit() {
            return buffer.beginBatchEdit();
        }

        @Override
        public boolean endBatchEdit() {
            return buffer.endBatchEdit();
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            return buffer.commitText(text, newCursorPosition);
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            return buffer.setComposingText(text, newCursorPosition);
        }

        @Override
        public boolean finishComposingText() {
            return buffer.finishComposingText();
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            return buffer.getTextBeforeCursor(n, flags);
        }
    }

    // 공개 인터페이스나 공개 상위 클래스 없이 public 메서드만 가진 비공개 목이다.
    static final class PackagePrivateInaccessibleIc {
        private final SpanBuffer buffer;

        PackagePrivateInaccessibleIc(SpanBuffer buffer) {
            this.buffer = buffer;
        }

        public boolean beginBatchEdit() {
            return buffer.beginBatchEdit();
        }

        public boolean endBatchEdit() {
            return buffer.endBatchEdit();
        }

        public boolean commitText(CharSequence text, int newCursorPosition) {
            return buffer.commitText(text, newCursorPosition);
        }

        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            return buffer.setComposingText(text, newCursorPosition);
        }

        public boolean finishComposingText() {
            return buffer.finishComposingText();
        }

        public CharSequence getTextBeforeCursor(int n, int flags) {
            return buffer.getTextBeforeCursor(n, flags);
        }
    }

    // android.view.inputmethod.InputConnection 기반 비공개 목을 생성한다.
    public static Bundle newAndroidIc() {
        SpanBuffer buffer = new SpanBuffer();
        return new Bundle(new PackagePrivateAndroidIc(buffer), new Probe(buffer));
    }

    // 일반 공개 인터페이스 PublicIcLike 기반 비공개 목을 생성한다.
    public static Bundle newCustomPublicIc() {
        SpanBuffer buffer = new SpanBuffer();
        return new Bundle(new PackagePrivateCustomIc(buffer), new Probe(buffer));
    }

    // 공개 인터페이스·상위 클래스가 없는 비공개 목을 생성한다.
    public static Bundle newInaccessibleIc() {
        SpanBuffer buffer = new SpanBuffer();
        return new Bundle(new PackagePrivateInaccessibleIc(buffer), new Probe(buffer));
    }
}
