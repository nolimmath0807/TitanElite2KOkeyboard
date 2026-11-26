// 안드로이드 SDK 없이 실제 smali 흐름과 비공개 목으로 Tail 키 훅 로직을 검증하는 테스트.
package jc;

import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import extmock.NonPublicMocks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TailTest {
    private static final int ACTION_DOWN = 0;
    private static final int ACTION_UP = 1;
    private static final int META_CAPS_LOCK_ON = 0x100000;

    private static int passed = 0;
    private static long clock = 1000L;
    private static final Map<Integer, Long> downTimes = new HashMap<>();

    // 실제 android.view.KeyEvent의 주요 접근자를 모방하는 테스트 이벤트다.
    public static class FakeKeyEvent {
        private final long downTime;
        private final long eventTime;
        private final int action;
        private final int repeatCount;
        private final int keyCode;
        private final int metaState;

        public FakeKeyEvent(
            long downTime,
            long eventTime,
            int action,
            int repeatCount,
            int keyCode,
            int metaState
        ) {
            this.downTime = downTime;
            this.eventTime = eventTime;
            this.action = action;
            this.repeatCount = repeatCount;
            this.keyCode = keyCode;
            this.metaState = metaState;
        }

        public FakeKeyEvent(long eventTime, int action, int repeatCount, int keyCode, int metaState) {
            this(eventTime, eventTime, action, repeatCount, keyCode, metaState);
        }

        public FakeKeyEvent copy() {
            return new FakeKeyEvent(downTime, eventTime, action, repeatCount, keyCode, metaState);
        }

        public long getDownTime() { return downTime; }
        public long getEventTime() { return eventTime; }
        public int getAction() { return action; }
        public int getRepeatCount() { return repeatCount; }
        public int getKeyCode() { return keyCode; }
        public int getMetaState() { return metaState; }
    }

    // 실제 android.view.inputmethod.EditorInfo의 inputType 필드를 모방하는 목이다.
    public static class FakeEditorInfo {
        public int inputType;

        public FakeEditorInfo(int inputType) {
            this.inputType = inputType;
        }
    }

    // 일반 공개 InputConnection 동작과 호출 로그를 기록하는 테스트용 목이다.
    public static class FakeInputConnection implements InputConnection {
        private final StringBuilder committed = new StringBuilder();
        private String composing = "";
        private final List<String> calls = new ArrayList<>();

        @Override
        public boolean beginBatchEdit() {
            calls.add("beginBatchEdit");
            return true;
        }

        @Override
        public boolean endBatchEdit() {
            calls.add("endBatchEdit");
            return true;
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            String s = text == null ? "" : text.toString();
            calls.add("commitText:" + s);
            composing = "";
            committed.append(s);
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            String s = text == null ? "" : text.toString();
            calls.add("setComposingText:" + s);
            composing = s;
            return true;
        }

        @Override
        public boolean finishComposingText() {
            calls.add("finishComposingText");
            committed.append(composing);
            composing = "";
            return true;
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            String all = text();
            if (n <= 0 || all.isEmpty()) {
                return "";
            }
            return all.substring(Math.max(0, all.length() - n));
        }

        @Override
        public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
            String all = text();
            int start = Math.max(0, all.length() - beforeLength);
            return new SurroundingText(all.substring(start), all.length() - start, all.length() - start, start);
        }

        @Override
        public boolean setComposingRegion(int start, int end) {
            calls.add("setComposingRegion:" + start + "," + end);
            String all = text();
            committed.setLength(0);
            committed.append(all, 0, start);
            composing = all.substring(start, end);
            return true;
        }

        // 앱이 조합 중 글자를 스스로 확정하는 동작(빈 입력창에 첫 글자가 들어갈 때 등)을 흉내 낸다.
        public void appCommitsComposing() {
            committed.append(composing);
            composing = "";
        }

        public void externalInject(String s) {
            finishComposingText();
            committed.append(s);
        }

        public String text() {
            return committed.toString() + composing;
        }

        public String composingText() {
            return composing;
        }

        public List<String> calls() {
            return new ArrayList<>(calls);
        }

        public void clearCalls() {
            calls.clear();
        }
    }

    // 공개 목과 extmock 비공개 구현체를 모두 보관할 수 있는 HDKeyboardService 대역이다.
    public static class FakeService {
        public Object ic;
        public FakeEditorInfo ei;

        public FakeService(Object ic, FakeEditorInfo ei) {
            this.ic = ic;
            this.ei = ei;
        }

        public Object getCurrentInputConnection() {
            return ic;
        }

        public FakeEditorInfo getCurrentInputEditorInfo() {
            return ei;
        }
    }

    // h3/c 내부의 KikaLatinInputConnectionRender 필드를 모방하는 렌더 래퍼 목이다.
    public static class FakeRender {
        @SuppressWarnings("unused")
        private final InputConnection ic;

        public FakeRender(InputConnection ic) {
            this.ic = ic;
        }
    }

    // h3/c 단독 진입 시 IC와 EditorInfo 필드 리플렉션 탐색을 검증하기 위한 목이다.
    public static class FakeH3c {
        @SuppressWarnings("unused")
        private final FakeRender render;
        @SuppressWarnings("unused")
        private final InputConnection ic;
        @SuppressWarnings("unused")
        private final FakeEditorInfo editorInfo;

        public FakeH3c(Object ic, FakeEditorInfo editorInfo) {
            this(ic, editorInfo, false);
        }

        public FakeH3c(Object ic, FakeEditorInfo editorInfo, boolean viaRender) {
            InputConnection typedIc = (ic instanceof InputConnection) ? (InputConnection) ic : null;
            if (viaRender) {
                this.render = typedIc == null ? null : new FakeRender(typedIc);
                this.ic = null;
            } else {
                this.render = null;
                this.ic = typedIc;
            }
            this.editorInfo = editorInfo;
        }
    }

    private static void checkEq(String name, String expected, String actual) {
        assert expected.equals(actual) : name + " failed: expected=[" + expected + "], actual=[" + actual + "]";
        if (!expected.equals(actual)) {
            throw new AssertionError(name + " failed: expected=[" + expected + "], actual=[" + actual + "]");
        }
        passed++;
    }

    private static void checkInt(String name, int expected, int actual) {
        assert expected == actual : name + " failed: expected=" + expected + ", actual=" + actual;
        if (expected != actual) {
            throw new AssertionError(name + " failed: expected=" + expected + ", actual=" + actual);
        }
        passed++;
    }

    private static void checkBool(String name, boolean expected, boolean actual) {
        assert expected == actual : name + " failed: expected=" + expected + ", actual=" + actual;
        if (expected != actual) {
            throw new AssertionError(name + " failed: expected=" + expected + ", actual=" + actual);
        }
        passed++;
    }

    private static void checkTrue(String name, boolean condition) {
        assert condition : name + " failed";
        if (!condition) {
            throw new AssertionError(name + " failed");
        }
        passed++;
    }

    private static int countCalls(List<String> calls, String target) {
        int count = 0;
        for (String call : calls) {
            if (target.equals(call)) {
                count++;
            }
        }
        return count;
    }

    private static int keyOf(char ch) {
        char lo = Character.toLowerCase(ch);
        return Tail.KEYCODE_A + (lo - 'a');
    }

    private static void resetState() {
        Tail.resetAllForTest();
        downTimes.clear();
    }

    // 실제 HDKeyboardService.smali 흐름대로 onKey가 false일 때만 h3/c.p 복제본을 전달한다.
    private static boolean dispatchServiceEvent(FakeService svc, FakeKeyEvent ev) {
        boolean r1 = Tail.onKey(svc, ev);
        if (!r1) {
            FakeH3c h3c = new FakeH3c(svc.ic, svc.ei);
            boolean r2 = Tail.p(h3c, ev.copy());
            checkBool("미소비 이벤트 h3/c.p 복제 전달 반환값", false, r2);
        }
        return r1;
    }

    private static boolean sendDown(FakeService svc, int keyCode, int meta, int repeat) {
        clock += 10L;
        long downTime;
        if (repeat == 0) {
            downTime = clock;
            downTimes.put(Integer.valueOf(keyCode), Long.valueOf(downTime));
        } else {
            Long saved = downTimes.get(Integer.valueOf(keyCode));
            downTime = saved == null ? clock : saved.longValue();
        }
        FakeKeyEvent ev = new FakeKeyEvent(downTime, clock, ACTION_DOWN, repeat, keyCode, meta);
        return dispatchServiceEvent(svc, ev);
    }

    private static boolean sendUp(FakeService svc, int keyCode, int meta) {
        clock += 10L;
        Long saved = downTimes.remove(Integer.valueOf(keyCode));
        long downTime = saved == null ? clock : saved.longValue();
        FakeKeyEvent ev = new FakeKeyEvent(downTime, clock, ACTION_UP, 0, keyCode, meta);
        return dispatchServiceEvent(svc, ev);
    }

    private static boolean sendTap(FakeService svc, int keyCode, int meta) {
        boolean downConsumed = sendDown(svc, keyCode, meta, 0);
        boolean upConsumed = sendUp(svc, keyCode, meta);
        checkBool("ACTION_UP 미소비", false, upConsumed);
        return downConsumed;
    }

    private static boolean sendH3cTap(FakeH3c h3c, int keyCode, int meta) {
        clock += 10L;
        long downTime = clock;
        FakeKeyEvent downEv = new FakeKeyEvent(downTime, downTime, ACTION_DOWN, 0, keyCode, meta);
        boolean downConsumed = Tail.p(h3c, downEv);
        clock += 10L;
        FakeKeyEvent upEv = new FakeKeyEvent(downTime, clock, ACTION_UP, 0, keyCode, meta);
        boolean upConsumed = Tail.p(h3c, upEv);
        checkBool("h3/c 단독 진입 ACTION_UP 미소비", false, upConsumed);
        return downConsumed;
    }

    // 1. 기본 두벌식 입력과 Shift 단독 눌림 유지 흐름을 검증한다.
    private static void testBasicDubeolsikAndShift() {
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "dkssudgktpdy".toCharArray()) {
            checkBool("문자 입력 소비 " + c, true, sendTap(svc, keyOf(c), 0));
        }
        checkEq("안녕하세요 조합 결과", "안녕하세요", ic.text());
        checkEq("마지막 글자 조합 중", "요", ic.composingText());

        // 스페이스 입력 시 조합을 확정하고 false를 반환해야 한다.
        checkBool("스페이스 통과", false, sendTap(svc, Tail.KEYCODE_SPACE, 0));
        checkEq("스페이스 후 조합 해제", "", ic.composingText());
        checkEq("스페이스 후 텍스트 유지", "안녕하세요", ic.text());

        // Shift 단독 DOWN은 조합을 끊지 않고 다음 키와 결합해 '갔다'를 만든다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("Shift 테스트 r 소비", true, sendTap(svc, keyOf('r'), 0));
        checkBool("Shift 테스트 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkBool("Shift 단독 DOWN 통과", false, sendDown(svc, Tail.KEYCODE_SHIFT_LEFT, Tail.META_SHIFT_MASK, 0));
        checkEq("Shift 후 조합 유지", "가", ic.composingText());
        checkBool("Shift+t 소비", true, sendTap(svc, keyOf('t'), Tail.META_SHIFT_MASK));
        checkBool("Shift UP 통과", false, sendUp(svc, Tail.KEYCODE_SHIFT_LEFT, 0));
        checkBool("Shift 테스트 e 소비", true, sendTap(svc, keyOf('e'), 0));
        checkBool("Shift 테스트 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("Shift 결합 갔다", "갔다", ic.text());
    }

    // 2. XOR 충돌 회귀, 동일 시각 비충돌, 복제 이벤트 결과 보존 및 h3/c 단독 진입을 검증한다.
    private static void testXorCollisionClonePreservationAndH3c() {
        // Codex 제시 정확 재현 사례(D eventTime=1000 keyCode=32 직후 R eventTime=1026 keyCode=46)를 검증한다.
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        FakeKeyEvent evD = new FakeKeyEvent(1000L, 1000L, ACTION_DOWN, 0, 32, 0);
        FakeKeyEvent evR = new FakeKeyEvent(1026L, 1026L, ACTION_DOWN, 0, 46, 0);
        checkBool("XOR 충돌 회귀 D 소비", true, Tail.onKey(svc, evD));
        checkBool("XOR 충돌 회귀 R 소비", true, Tail.onKey(svc, evR));
        checkEq("XOR 충돌 회귀 텍스트 ㅇㄱ", "ㅇㄱ", ic.text());
        checkEq("XOR 충돌 회귀 조합 ㄱ", "ㄱ", ic.composingText());

        // 같은 eventTime에 keyCode만 다른 두 이벤트가 충돌하지 않아야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("동일 시각 다른 keyCode r 소비", true, Tail.onKey(svc, new FakeKeyEvent(2000L, 2000L, ACTION_DOWN, 0, keyOf('r'), 0)));
        checkBool("동일 시각 다른 keyCode k 소비", true, Tail.onKey(svc, new FakeKeyEvent(2000L, 2000L, ACTION_DOWN, 0, keyOf('k'), 0)));
        checkEq("동일 시각 다른 keyCode 조합 결과", "가", ic.text());

        // 같은 eventTime에 action만 다른 이벤트(DOWN 후 UP)가 충돌하지 않고 held 상태를 해제해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("동일 시각 DOWN 소비", true, Tail.onKey(svc, new FakeKeyEvent(3000L, 3000L, ACTION_DOWN, 0, keyOf('r'), 0)));
        checkBool("동일 시각 UP 미소비", false, Tail.onKey(svc, new FakeKeyEvent(3000L, 3000L, ACTION_UP, 0, keyOf('r'), 0)));
        checkBool("동일 시각 UP 이후 longPress 미소비", false, Tail.longPress(svc, keyOf('r')));
        checkEq("동일 시각 UP 이후 ㄱ 유지", "ㄱ", ic.text());

        // 같은 eventTime에 repeat만 다른 이벤트(repeat=0 후 repeat=1)가 충돌하지 않아야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("동일 시각 repeat=0 소비", true, Tail.onKey(svc, new FakeKeyEvent(4000L, 4000L, ACTION_DOWN, 0, keyOf('r'), 0)));
        checkBool("동일 시각 repeat=1 소비", true, Tail.onKey(svc, new FakeKeyEvent(4000L, 4000L, ACTION_DOWN, 1, keyOf('r'), 0)));
        checkEq("동일 시각 repeat=1 승격 ㄲ", "ㄲ", ic.text());

        // onKey에서 미소비(false)된 이벤트가 h3/c.p 복제본으로 넘어가도 중복 처리 없이 false를 반환해야 한다.
        resetState();
        NonPublicMocks.Bundle spaceBundle = NonPublicMocks.newAndroidIc();
        FakeEditorInfo normalEi = new FakeEditorInfo(0x01);
        svc = new FakeService(spaceBundle.ic, normalEi);
        FakeH3c h3c = new FakeH3c(spaceBundle.ic, normalEi);
        checkBool("스페이스 복제 사전 r 소비", true, sendTap(svc, keyOf('r'), 0));
        checkBool("스페이스 복제 사전 k 소비", true, sendTap(svc, keyOf('k'), 0));
        spaceBundle.probe.clearCalls();
        FakeKeyEvent spaceEv = new FakeKeyEvent(5000L, 5000L, ACTION_DOWN, 0, Tail.KEYCODE_SPACE, 0);
        checkBool("스페이스 onKey 미소비", false, Tail.onKey(svc, spaceEv));
        checkInt("스페이스 onKey finishComposingText 1회", 1, countCalls(spaceBundle.probe.calls(), "finishComposingText"));
        checkBool("스페이스 복제본 Tail.p 미소비 유지", false, Tail.p(h3c, spaceEv.copy()));
        checkInt("스페이스 복제본 finishComposingText 중복 없음", 1, countCalls(spaceBundle.probe.calls(), "finishComposingText"));
        checkEq("스페이스 복제본 조합 해제", "", spaceBundle.probe.composingText());
        checkEq("스페이스 복제본 텍스트 유지", "가", spaceBundle.probe.text());

        // onKey에서 소비(true)된 Alt+Space 복제본이 h3/c.p에 도달해도 이중 전환 없이 true를 보존해야 한다.
        resetState();
        NonPublicMocks.Bundle toggleBundle = NonPublicMocks.newAndroidIc();
        svc = new FakeService(toggleBundle.ic, normalEi);
        h3c = new FakeH3c(toggleBundle.ic, normalEi);
        checkBool("Alt+Space 복제 사전 r 소비", true, sendTap(svc, keyOf('r'), 0));
        toggleBundle.probe.clearCalls();
        FakeKeyEvent altSpaceEv = new FakeKeyEvent(6000L, 6000L, ACTION_DOWN, 0, Tail.KEYCODE_SPACE, Tail.META_ALT_MASK);
        checkBool("Alt+Space onKey 소비", true, Tail.onKey(svc, altSpaceEv));
        checkBool("Alt+Space 후 EN 모드", false, Tail.koMode);
        checkInt("Alt+Space onKey finishComposingText 1회", 1, countCalls(toggleBundle.probe.calls(), "finishComposingText"));
        checkBool("Alt+Space 복제본 Tail.p true 보존", true, Tail.p(h3c, altSpaceEv.copy()));
        checkBool("Alt+Space 복제본 이중 전환 없음", false, Tail.koMode);
        checkInt("Alt+Space 복제본 finishComposingText 중복 없음", 1, countCalls(toggleBundle.probe.calls(), "finishComposingText"));

        // onKey에서 소비(true)된 한글 글자 복제본이 h3/c.p에 도달해도 이중 입력 없이 true를 보존해야 한다.
        resetState();
        NonPublicMocks.Bundle charBundle = NonPublicMocks.newAndroidIc();
        svc = new FakeService(charBundle.ic, normalEi);
        h3c = new FakeH3c(charBundle.ic, normalEi);
        FakeKeyEvent charEv = new FakeKeyEvent(7000L, 7000L, ACTION_DOWN, 0, keyOf('r'), 0);
        checkBool("한글 글자 onKey 소비", true, Tail.onKey(svc, charEv));
        checkEq("한글 글자 1회 입력 ㄱ", "ㄱ", charBundle.probe.text());
        int callsBeforeClone = charBundle.probe.calls().size();
        checkBool("한글 글자 복제본 Tail.p true 보존", true, Tail.p(h3c, charEv.copy()));
        checkEq("한글 글자 복제본 이중 입력 없음", "ㄱ", charBundle.probe.text());
        checkInt("한글 글자 복제본 추가 IC 호출 없음", callsBeforeClone, charBundle.probe.calls().size());

        // h3/c.p 단독 진입(직접 IC 필드와 Render 내부 IC 필드)에서 일반 입력과 비밀번호 우회를 검증한다.
        resetState();
        NonPublicMocks.Bundle h3cDirectBundle = NonPublicMocks.newAndroidIc();
        FakeH3c h3cDirect = new FakeH3c(h3cDirectBundle.ic, new FakeEditorInfo(0x01), false);
        checkBool("h3/c 직접 필드 단독 r 소비", true, sendH3cTap(h3cDirect, keyOf('r'), 0));
        checkBool("h3/c 직접 필드 단독 k 소비", true, sendH3cTap(h3cDirect, keyOf('k'), 0));
        checkEq("h3/c 직접 필드 단독 조합 결과", "가", h3cDirectBundle.probe.text());
        checkEq("h3/c 직접 필드 단독 조합 중", "가", h3cDirectBundle.probe.composingText());

        resetState();
        NonPublicMocks.Bundle h3cRenderBundle = NonPublicMocks.newAndroidIc();
        FakeH3c h3cRender = new FakeH3c(h3cRenderBundle.ic, new FakeEditorInfo(0x01), true);
        for (char c : "gks".toCharArray()) {
            checkBool("h3/c Render 경유 단독 소비 " + c, true, sendH3cTap(h3cRender, keyOf(c), 0));
        }
        checkEq("h3/c Render 경유 단독 조합 결과", "한", h3cRenderBundle.probe.text());

        resetState();
        NonPublicMocks.Bundle h3cPwdBundle = NonPublicMocks.newAndroidIc();
        FakeH3c h3cPwd = new FakeH3c(h3cPwdBundle.ic, new FakeEditorInfo(0x01 | 0x80), false);
        checkBool("h3/c 단독 진입 비밀번호란 우회", false, sendH3cTap(h3cPwd, keyOf('r'), 0));
        checkEq("h3/c 단독 진입 비밀번호란 입력 없음", "", h3cPwdBundle.probe.text());

        resetState();
        NonPublicMocks.Bundle h3cNumPwdBundle = NonPublicMocks.newAndroidIc();
        FakeH3c h3cNumPwd = new FakeH3c(h3cNumPwdBundle.ic, new FakeEditorInfo(0x02 | 0x10), true);
        checkBool("h3/c Render 경유 숫자 비밀번호란 우회", false, sendH3cTap(h3cNumPwd, keyOf('r'), 0));
        checkEq("h3/c Render 경유 숫자 비밀번호란 입력 없음", "", h3cNumPwdBundle.probe.text());
    }

    // 3. 일반 DEL, CapsLock+DEL 및 Ctrl/Alt/Shift+DEL 조합 확정 통과 동작을 검증한다.
    private static void testDeleteAndMetaDelete() {
        // 기존 DEL 획 단위 삭제와 빈 버퍼 통과를 검증한다.
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "ekfr".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkEq("DEL 전 닭", "닭", ic.text());
        checkBool("일반 DEL 1", true, sendTap(svc, Tail.KEYCODE_DEL, 0));
        checkEq("일반 DEL 1 결과 달", "달", ic.text());
        checkBool("일반 DEL 2", true, sendTap(svc, Tail.KEYCODE_DEL, 0));
        checkEq("일반 DEL 2 결과 다", "다", ic.text());
        checkBool("일반 DEL 3", true, sendTap(svc, Tail.KEYCODE_DEL, 0));
        checkEq("일반 DEL 3 결과 ㄷ", "ㄷ", ic.text());
        checkBool("일반 DEL 4", true, sendTap(svc, Tail.KEYCODE_DEL, 0));
        checkEq("일반 DEL 4 빈 문자열", "", ic.text());
        checkBool("빈 버퍼 DEL 통과", false, sendTap(svc, Tail.KEYCODE_DEL, 0));

        // CapsLock(0x100000)만 켜진 DEL은 일반 조합 백스페이스와 동일하게 동작해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "ekfr".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkBool("CapsLock+DEL 1 소비", true, sendTap(svc, Tail.KEYCODE_DEL, META_CAPS_LOCK_ON));
        checkEq("CapsLock+DEL 1 결과 달", "달", ic.text());
        checkBool("CapsLock+DEL 2 소비", true, sendTap(svc, Tail.KEYCODE_DEL, META_CAPS_LOCK_ON));
        checkEq("CapsLock+DEL 2 결과 다", "다", ic.text());
        checkBool("CapsLock+DEL 3 소비", true, sendTap(svc, Tail.KEYCODE_DEL, META_CAPS_LOCK_ON));
        checkEq("CapsLock+DEL 3 결과 ㄷ", "ㄷ", ic.text());
        checkBool("CapsLock+DEL 4 소비", true, sendTap(svc, Tail.KEYCODE_DEL, META_CAPS_LOCK_ON));
        checkEq("CapsLock+DEL 4 빈 문자열", "", ic.text());
        checkBool("CapsLock+DEL 빈 버퍼 통과", false, sendTap(svc, Tail.KEYCODE_DEL, META_CAPS_LOCK_ON));

        // Ctrl+DEL은 '닭' 조합을 확정하고 텍스트를 유지한 채 false를 반환해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "ekfr".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkBool("Ctrl+DEL 통과", false, sendTap(svc, Tail.KEYCODE_DEL, Tail.META_CTRL_MASK));
        checkEq("Ctrl+DEL 후 조합 확정", "", ic.composingText());
        checkEq("Ctrl+DEL 후 텍스트 보존", "닭", ic.text());

        // Alt+DEL은 '가' 조합을 확정하고 텍스트를 유지한 채 false를 반환해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "rk".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkBool("Alt+DEL 통과", false, sendTap(svc, Tail.KEYCODE_DEL, Tail.META_ALT_MASK));
        checkEq("Alt+DEL 후 조합 확정", "", ic.composingText());
        checkEq("Alt+DEL 후 텍스트 보존", "가", ic.text());

        // Shift+DEL은 '나' 조합을 확정하고 텍스트를 유지한 채 false를 반환해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        for (char c : "sk".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkBool("Shift+DEL 통과", false, sendTap(svc, Tail.KEYCODE_DEL, Tail.META_SHIFT_MASK));
        checkEq("Shift+DEL 후 조합 확정", "", ic.composingText());
        checkEq("Shift+DEL 후 텍스트 보존", "나", ic.text());
    }

    // 4. 비공개 InputConnection 리플렉션 3종과 commitText/setComposingText 실패 롤백을 검증한다.
    private static void testNonPublicIcReflectionAndRollback() {
        // 비공개 클래스 + android.view.inputmethod.InputConnection 공개 인터페이스 경로를 검증한다.
        resetState();
        NonPublicMocks.Bundle androidBundle = NonPublicMocks.newAndroidIc();
        FakeService svc = new FakeService(androidBundle.ic, new FakeEditorInfo(0x01));
        for (char c : "gksrmf".toCharArray()) {
            checkBool("Android 비공개 IC 소비 " + c, true, sendTap(svc, keyOf(c), 0));
        }
        checkEq("Android 비공개 IC 텍스트 한글", "한글", androidBundle.probe.text());
        checkEq("Android 비공개 IC 조합 글", "글", androidBundle.probe.composingText());

        // 비공개 클래스 + 일반 공개 인터페이스 PublicIcLike 경로를 검증한다.
        resetState();
        NonPublicMocks.Bundle customBundle = NonPublicMocks.newCustomPublicIc();
        svc = new FakeService(customBundle.ic, new FakeEditorInfo(0x01));
        checkBool("일반 공개 인터페이스 비공개 IC r 소비", true, sendTap(svc, keyOf('r'), 0));
        checkBool("일반 공개 인터페이스 비공개 IC k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("일반 공개 인터페이스 비공개 IC 텍스트 가", "가", customBundle.probe.text());
        checkEq("일반 공개 인터페이스 비공개 IC 조합 가", "가", customBundle.probe.composingText());

        // 공개 인터페이스가 없는 비공개 클래스에서는 리플렉션 실패 후 오토마타 상태를 빈 상태로 롤백해야 한다.
        resetState();
        NonPublicMocks.Bundle inaccessibleBundle = NonPublicMocks.newInaccessibleIc();
        svc = new FakeService(inaccessibleBundle.ic, new FakeEditorInfo(0x01));
        checkBool("비접근 비공개 IC r 실패 미소비", false, sendTap(svc, keyOf('r'), 0));
        checkEq("비접근 비공개 IC 버퍼 빈값", "", inaccessibleBundle.probe.text());
        checkInt("비접근 비공개 IC 호출 없음", 0, inaccessibleBundle.probe.calls().size());
        checkBool("비접근 비공개 IC 롤백으로 조합 없음", false, Tail.hangul.isComposing());
        checkEq("비접근 비공개 IC 롤백 후 composing 빈값", "", Tail.hangul.composing());
        checkBool("비접근 비공개 IC 빈 상태 DEL 통과", false, sendTap(svc, Tail.KEYCODE_DEL, 0));

        // setComposingText 실패 시 false를 반환하고 직전 조합 상태('ㄱ')로 복구해야 한다.
        resetState();
        NonPublicMocks.Bundle failCompBundle = NonPublicMocks.newAndroidIc();
        svc = new FakeService(failCompBundle.ic, new FakeEditorInfo(0x01));
        checkBool("setComposing 실패 전 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        failCompBundle.probe.setFailSetComposing(true);
        checkBool("setComposingText 실패 시 k 미소비", false, sendTap(svc, keyOf('k'), 0));
        checkEq("setComposingText 실패 후 텍스트 ㄱ 유지", "ㄱ", failCompBundle.probe.text());
        checkEq("setComposingText 실패 후 조합 ㄱ 유지", "ㄱ", failCompBundle.probe.composingText());
        failCompBundle.probe.setFailSetComposing(false);
        checkBool("setComposingText 복구 후 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("setComposingText 롤백 복구 후 가 조합", "가", failCompBundle.probe.text());
        checkEq("setComposingText 롤백 복구 후 조합 가", "가", failCompBundle.probe.composingText());

        // commitText 실패 사례 1(확정+새 조합 키 'ㄱ' 뒤 'ㄴ') 롤백을 검증한다.
        resetState();
        NonPublicMocks.Bundle failCommitNew = NonPublicMocks.newAndroidIc();
        svc = new FakeService(failCommitNew.ic, new FakeEditorInfo(0x01));
        checkBool("commit 실패1 사전 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        failCommitNew.probe.setFailCommit(true);
        checkBool("commitText 실패 시 ㄴ 미소비", false, sendTap(svc, keyOf('s'), 0));
        checkEq("commit 실패1 후 텍스트 ㄱ 유지", "ㄱ", failCommitNew.probe.text());
        checkEq("commit 실패1 후 조합 ㄱ 유지", "ㄱ", failCommitNew.probe.composingText());
        failCommitNew.probe.setFailCommit(false);
        checkBool("commit 실패1 복구 후 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("commit 실패1 롤백 검증 가 조합", "가", failCommitNew.probe.text());

        // commitText 실패 사례 2(백스페이스 끝단 'ㄱ' 뒤 DEL) 롤백을 검증한다.
        resetState();
        NonPublicMocks.Bundle failCommitDel = NonPublicMocks.newAndroidIc();
        svc = new FakeService(failCommitDel.ic, new FakeEditorInfo(0x01));
        checkBool("commit 실패2 사전 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        failCommitDel.probe.setFailCommit(true);
        checkBool("commitText 실패 시 끝단 DEL 미소비", false, sendTap(svc, Tail.KEYCODE_DEL, 0));
        checkEq("commit 실패2 후 텍스트 ㄱ 유지", "ㄱ", failCommitDel.probe.text());
        checkEq("commit 실패2 후 조합 ㄱ 유지", "ㄱ", failCommitDel.probe.composingText());
        failCommitDel.probe.setFailCommit(false);
        checkBool("commit 실패2 복구 후 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("commit 실패2 롤백 검증 가 조합", "가", failCommitDel.probe.text());

        // commitText 실패 사례 3(shiftLast '압' 뒤 q repeat 및 longPress) 롤백을 검증한다.
        resetState();
        NonPublicMocks.Bundle failCommitShift = NonPublicMocks.newAndroidIc();
        svc = new FakeService(failCommitShift.ic, new FakeEditorInfo(0x01));
        checkBool("commit 실패3 사전 d 소비", true, sendTap(svc, keyOf('d'), 0));
        checkBool("commit 실패3 사전 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkBool("commit 실패3 사전 q DOWN 소비", true, sendDown(svc, keyOf('q'), 0, 0));
        checkEq("commit 실패3 사전 압 조합", "압", failCommitShift.probe.text());
        failCommitShift.probe.setFailCommit(true);
        checkBool("shiftLast commitText 실패 시 repeat=1 미소비", false, sendDown(svc, keyOf('q'), 0, 1));
        checkEq("commit 실패3 후 텍스트 압 유지", "압", failCommitShift.probe.text());
        checkEq("commit 실패3 후 조합 압 유지", "압", failCommitShift.probe.composingText());
        checkBool("shiftLast commitText 실패 시 longPress 미소비", false, Tail.longPress(svc, keyOf('q')));
        checkEq("commit 실패3 longPress 후 텍스트 압 유지", "압", failCommitShift.probe.text());
        failCommitShift.probe.setFailCommit(false);
        checkBool("commit 실패3 복구 후 repeat=2 소비", true, sendDown(svc, keyOf('q'), 0, 2));
        checkEq("commit 실패3 복구 후 아ㅃ 승격", "아ㅃ", failCommitShift.probe.text());
        checkBool("commit 실패3 q UP 미소비", false, sendUp(svc, keyOf('q'), 0));
        checkBool("commit 실패3 후속 k 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("commit 실패3 복구 검증 아빠 조합", "아빠", failCommitShift.probe.text());
    }

    // 앱이 첫 조합 글자를 스스로 확정해도 다음 글자가 덧붙지 않고 같은 음절로 이어져야 한다("ㅇ우리가" 회귀).
    private static void testAppCommitsFirstComposing() {
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("앱 확정 테스트 d 소비", true, sendTap(svc, keyOf('d'), 0));
        ic.appCommitsComposing();
        checkEq("앱 확정 직후 조합 없음", "", ic.composingText());
        for (char c : "nflrk".toCharArray()) {
            sendTap(svc, keyOf(c), 0);
        }
        checkEq("앱이 첫 글자를 확정해도 우리가", "우리가", ic.text());

        // 조합 중간(음절 끝)에서 앱이 확정해도 받침 이동이 정상이어야 한다.
        resetState();
        FakeInputConnection ic2 = new FakeInputConnection();
        svc = new FakeService(ic2, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('r'), 0);
        sendTap(svc, keyOf('k'), 0);
        sendTap(svc, keyOf('r'), 0);
        ic2.appCommitsComposing();
        sendTap(svc, keyOf('k'), 0);
        checkEq("각 확정 후 ㅏ 받침 이동 가가", "가가", ic2.text());
    }

    // 5. 커서 불일치 리셋 시 finishComposingText 선행 호출과 IC 교체 리셋을 검증한다.
    private static void testCursorMismatchFinishComposingAndIcSwap() {
        // 조합 스팬을 유지한 외부 텍스트 삽입 후 finishComposingText가 setComposingText보다 먼저 호출돼야 한다.
        resetState();
        NonPublicMocks.Bundle spanInsert = NonPublicMocks.newAndroidIc();
        FakeService svc = new FakeService(spanInsert.ic, new FakeEditorInfo(0x01));
        checkBool("스팬 삽입 테스트 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        spanInsert.probe.externalInsertKeepSpan("XYZ");
        spanInsert.probe.clearCalls();
        checkBool("스팬 삽입 후 ㅏ 소비", true, sendTap(svc, keyOf('k'), 0));
        List<String> insertCalls = spanInsert.probe.calls();
        int insertFinishIdx = insertCalls.indexOf("finishComposingText");
        int insertSetIdx = insertCalls.indexOf("setComposingText:ㅏ");
        checkTrue("스팬 삽입 후 finishComposingText 먼저 호출", insertFinishIdx >= 0 && insertSetIdx > insertFinishIdx);
        checkEq("스팬 삽입 후 기존 ㄱ 보존 및 ㄱXYZㅏ", "ㄱXYZㅏ", spanInsert.probe.text());
        checkEq("스팬 삽입 후 새 조합 ㅏ", "ㅏ", spanInsert.probe.composingText());

        // 조합 스팬을 유지한 채 커서를 0으로 이동한 뒤에도 finishComposingText가 먼저 호출돼야 한다.
        resetState();
        NonPublicMocks.Bundle spanMove = NonPublicMocks.newAndroidIc();
        svc = new FakeService(spanMove.ic, new FakeEditorInfo(0x01));
        checkBool("커서 이동 테스트 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        spanMove.probe.moveCursor(0);
        spanMove.probe.clearCalls();
        checkBool("커서 이동 후 ㅏ 소비", true, sendTap(svc, keyOf('k'), 0));
        List<String> moveCalls = spanMove.probe.calls();
        int moveFinishIdx = moveCalls.indexOf("finishComposingText");
        int moveSetIdx = moveCalls.indexOf("setComposingText:ㅏ");
        checkTrue("커서 이동 후 finishComposingText 먼저 호출", moveFinishIdx >= 0 && moveSetIdx > moveFinishIdx);
        checkEq("커서 0 이동 후 최종 텍스트 ㅏㄱ", "ㅏㄱ", spanMove.probe.text());
        checkEq("커서 0 이동 후 새 조합 ㅏ", "ㅏ", spanMove.probe.composingText());

        // 기존 FakeInputConnection 외부 편집 및 InputConnection 교체 시 상태 분리를 검증한다.
        resetState();
        FakeInputConnection ic1 = new FakeInputConnection();
        svc = new FakeService(ic1, new FakeEditorInfo(0x01));
        checkBool("외부 편집 테스트 ㄱ 소비", true, sendTap(svc, keyOf('r'), 0));
        ic1.externalInject("XYZ");
        checkBool("외부 편집 후 ㅏ 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("외부 편집 후 리셋 ㄱXYZㅏ", "ㄱXYZㅏ", ic1.text());

        FakeInputConnection ic2 = new FakeInputConnection();
        svc.ic = ic2;
        checkBool("IC 교체 후 ㅏ 소비", true, sendTap(svc, keyOf('k'), 0));
        checkEq("새 InputConnection 리셋 ㅏ", "ㅏ", ic2.text());
    }

    // 6. 정상 길게 누름, ACTION_UP held 해제, 키 롤오버 및 겹모음 shiftLast 보호를 검증한다.
    private static void testLongPressActionUpAndCompoundVowelProtection() {
        // 정상 길게 누름(repeat>0 선행 후 longPress 중복 차단)을 검증한다.
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('d'), 0);
        sendTap(svc, keyOf('k'), 0);
        checkBool("압 q DOWN 소비", true, sendDown(svc, keyOf('q'), 0, 0));
        checkEq("길게 누름 전 압", "압", ic.text());
        checkBool("repeat=1 소비", true, sendDown(svc, keyOf('q'), 0, 1));
        checkEq("repeat=1 후 아ㅃ", "아ㅃ", ic.text());
        checkBool("longPress 중복 소비", true, Tail.longPress(svc, keyOf('q')));
        checkBool("repeat=2 소비", true, sendDown(svc, keyOf('q'), 0, 2));
        checkEq("중복 변환 없음 아ㅃ", "아ㅃ", ic.text());
        checkBool("q UP 미소비", false, sendUp(svc, keyOf('q'), 0));
        sendTap(svc, keyOf('k'), 0);
        checkEq("아빠 완성", "아빠", ic.text());

        // longPress가 먼저 호출되고 뒤이어 repeat=1이 와도 1회만 적용돼야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("longPress 선행 r DOWN", true, sendDown(svc, keyOf('r'), 0, 0));
        checkBool("longPress 선행 소비", true, Tail.longPress(svc, keyOf('r')));
        checkEq("longPress ㄱ->ㄲ", "ㄲ", ic.text());
        checkBool("후행 repeat=1 소비", true, sendDown(svc, keyOf('r'), 0, 1));
        checkEq("후행 repeat 유지 ㄲ", "ㄲ", ic.text());
        checkBool("longPress 선행 r UP", false, sendUp(svc, keyOf('r'), 0));

        // Alt+W 길게 누름은 가로채지 않고 그대로 통과해야 한다.
        checkBool("Alt+W DOWN 통과", false, sendDown(svc, keyOf('w'), Tail.META_ALT_MASK, 0));
        checkBool("Alt+W longPress 통과", false, Tail.longPress(svc, keyOf('w')));
        checkBool("Alt+W UP 통과", false, sendUp(svc, keyOf('w'), Tail.META_ALT_MASK));

        // r DOWN -> r UP 이후 늦은 longPress는 false를 반환하고 'ㄱ'을 유지해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("UP 테스트1 r DOWN", true, sendDown(svc, keyOf('r'), 0, 0));
        checkBool("UP 테스트1 r UP 미소비", false, sendUp(svc, keyOf('r'), 0));
        checkBool("r UP 이후 늦은 longPress 미소비", false, Tail.longPress(svc, keyOf('r')));
        checkEq("늦은 longPress 이후 ㄱ 유지", "ㄱ", ic.text());

        // r DOWN -> r UP 이후 비정상 repeat=1 DOWN은 false를 반환하고 'ㄱ'을 유지해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("UP 테스트2 r DOWN", true, sendDown(svc, keyOf('r'), 0, 0));
        checkBool("UP 테스트2 r UP 미소비", false, sendUp(svc, keyOf('r'), 0));
        checkBool("r UP 이후 비정상 repeat=1 미소비", false, sendDown(svc, keyOf('r'), 0, 1));
        checkEq("비정상 repeat=1 이후 ㄱ 유지", "ㄱ", ic.text());

        // r DOWN -> k DOWN(held=k) -> r UP(held=k 유지) -> k UP(held 해제) 생명주기를 검증한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("롤오버 r DOWN", true, sendDown(svc, keyOf('r'), 0, 0));
        checkBool("롤오버 k DOWN", true, sendDown(svc, keyOf('k'), 0, 0));
        checkBool("롤오버 다른 키 r UP 미소비", false, sendUp(svc, keyOf('r'), 0));
        checkBool("r UP 이후 r longPress 미소비", false, Tail.longPress(svc, keyOf('r')));
        checkBool("r UP 이후에도 k held 유지(repeat=1 소비)", true, sendDown(svc, keyOf('k'), 0, 1));
        checkBool("r UP 이후에도 k held 유지(longPress 소비)", true, Tail.longPress(svc, keyOf('k')));
        checkBool("롤오버 k UP 미소비", false, sendUp(svc, keyOf('k'), 0));
        checkBool("k UP 이후 k longPress 미소비", false, Tail.longPress(svc, keyOf('k')));
        checkBool("k UP 이후 k repeat=1 미소비", false, sendDown(svc, keyOf('k'), 0, 1));
        checkEq("롤오버 최종 텍스트 가 유지", "가", ic.text());

        // 다른 downTime을 가진 repeat=1 이벤트는 같은 눌림 생명주기가 아니므로 거부해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        checkBool("downTime 테스트 r DOWN 소비", true, dispatchServiceEvent(svc, new FakeKeyEvent(8000L, 8000L, ACTION_DOWN, 0, keyOf('r'), 0)));
        checkBool("다른 downTime repeat=1 미소비", false, dispatchServiceEvent(svc, new FakeKeyEvent(7000L, 8010L, ACTION_DOWN, 1, keyOf('r'), 0)));
        checkEq("다른 downTime repeat=1 후 ㄱ 유지", "ㄱ", ic.text());
        checkBool("같은 downTime repeat=1 소비", true, dispatchServiceEvent(svc, new FakeKeyEvent(8000L, 8020L, ACTION_DOWN, 1, keyOf('r'), 0)));
        checkEq("같은 downTime repeat=1 후 ㄲ 승격", "ㄲ", ic.text());
        checkBool("downTime 테스트 r UP 미소비", false, dispatchServiceEvent(svc, new FakeKeyEvent(8000L, 8030L, ACTION_UP, 0, keyOf('r'), 0)));

        // 겹모음 '왜'(d+h+o)에서 o 길게 누름(repeat=1 및 longPress)이 겹모음을 깨지 않아야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('d'), 0);
        sendTap(svc, keyOf('h'), 0);
        checkBool("왜 o DOWN 소비", true, sendDown(svc, keyOf('o'), 0, 0));
        checkEq("왜 조합 완료", "왜", ic.text());
        checkBool("왜 o repeat=1 소비", true, sendDown(svc, keyOf('o'), 0, 1));
        checkEq("왜 repeat=1 후 겹모음 유지", "왜", ic.text());
        checkBool("왜 o longPress 소비", true, Tail.longPress(svc, keyOf('o')));
        checkEq("왜 longPress 후 겹모음 유지", "왜", ic.text());
        checkBool("왜 o UP 미소비", false, sendUp(svc, keyOf('o'), 0));

        // 겹모음 '왜'에서 longPress가 repeat보다 먼저 와도 겹모음을 유지해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('d'), 0);
        sendTap(svc, keyOf('h'), 0);
        checkBool("왜(선행LP) o DOWN 소비", true, sendDown(svc, keyOf('o'), 0, 0));
        checkBool("왜(선행LP) longPress 소비", true, Tail.longPress(svc, keyOf('o')));
        checkEq("왜(선행LP) longPress 후 유지", "왜", ic.text());
        checkBool("왜(선행LP) repeat=1 소비", true, sendDown(svc, keyOf('o'), 0, 1));
        checkEq("왜(선행LP) repeat=1 후 유지", "왜", ic.text());
        checkBool("왜(선행LP) o UP 미소비", false, sendUp(svc, keyOf('o'), 0));

        // 겹모음 '웨'(d+n+p)에서도 p 길게 누름이 겹모음을 유지해야 한다.
        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('d'), 0);
        sendTap(svc, keyOf('n'), 0);
        checkBool("웨 p DOWN 소비", true, sendDown(svc, keyOf('p'), 0, 0));
        checkEq("웨 조합 완료", "웨", ic.text());
        checkBool("웨 p repeat=1 소비", true, sendDown(svc, keyOf('p'), 0, 1));
        checkEq("웨 repeat=1 후 겹모음 유지", "웨", ic.text());
        checkBool("웨 p longPress 소비", true, Tail.longPress(svc, keyOf('p')));
        checkEq("웨 longPress 후 겹모음 유지", "웨", ic.text());
        checkBool("웨 p UP 미소비", false, sendUp(svc, keyOf('p'), 0));
    }

    // 7. Alt+Space 한영 전환, Ctrl+Space 통과 및 비밀번호 4종 우회를 검증한다.
    private static void testModeToggleAndPasswordBypass() {
        resetState();
        FakeInputConnection ic = new FakeInputConnection();
        FakeService svc = new FakeService(ic, new FakeEditorInfo(0x01));
        sendTap(svc, keyOf('r'), 0);
        sendTap(svc, keyOf('k'), 0);
        checkBool("Alt+Space 토글 소비", true, sendTap(svc, Tail.KEYCODE_SPACE, Tail.META_ALT_MASK));
        checkBool("EN 모드 전환됨", false, Tail.koMode);
        checkEq("토글 시 조합 확정", "", ic.composingText());
        checkBool("EN 모드에서 글자 통과", false, sendTap(svc, keyOf('a'), 0));
        checkBool("Alt+Space 재토글 소비", true, sendTap(svc, Tail.KEYCODE_SPACE, Tail.META_ALT_MASK));
        checkBool("KO 모드 복귀", true, Tail.koMode);
        sendTap(svc, keyOf('r'), 0);
        checkBool("Ctrl+Space 통과", false, sendTap(svc, Tail.KEYCODE_SPACE, Tail.META_CTRL_MASK));
        checkEq("Ctrl+Space 시 조합 확정", "", ic.composingText());

        // 비밀번호 4종과 일반 입력 2종의 판별 결과를 검증한다.
        checkBool("TEXT_PASSWORD", true, Tail.isPasswordInputType(0x01 | 0x80));
        checkBool("TEXT_VISIBLE_PASSWORD", true, Tail.isPasswordInputType(0x01 | 0x90));
        checkBool("TEXT_WEB_PASSWORD", true, Tail.isPasswordInputType(0x01 | 0xE0));
        checkBool("NUMBER_PASSWORD", true, Tail.isPasswordInputType(0x02 | 0x10));
        checkBool("TEXT_URI는 비밀번호 아님", false, Tail.isPasswordInputType(0x01 | 0x10));
        checkBool("TEXT_NORMAL은 비밀번호 아님", false, Tail.isPasswordInputType(0x01));

        resetState();
        ic = new FakeInputConnection();
        svc = new FakeService(ic, new FakeEditorInfo(0x01 | 0x80));
        checkBool("비밀번호란 글자 통과", false, sendTap(svc, keyOf('r'), 0));
        checkEq("비밀번호란 조합 없음", "", ic.text());
    }

    public static void main(String[] args) {
        // -ea 활성화 여부를 검증한다.
        boolean ea = false;
        assert (ea = true);
        if (!ea) {
            throw new IllegalStateException("Run with -ea to enable Java assertions.");
        }

        testBasicDubeolsikAndShift();
        testXorCollisionClonePreservationAndH3c();
        testDeleteAndMetaDelete();
        testNonPublicIcReflectionAndRollback();
        testCursorMismatchFinishComposingAndIcSwap();
        testAppCommitsFirstComposing();
        testLongPressActionUpAndCompoundVowelProtection();
        testModeToggleAndPasswordBypass();

        System.out.println("TailTest PASS (" + passed + " assertions)");
    }
}
