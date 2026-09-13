package com.dfkef.footballstock.user.support;

import java.io.Console;
import java.nio.CharBuffer;
import java.util.Arrays;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * DB에 직접 저장할 BCrypt 비밀번호 해시를 생성하는 수동 실행 도구다.
 *
 * <p>일반 애플리케이션 기동과 무관한 {@code main} 클래스이므로, 비밀번호 해시가
 * 필요한 시점에 이 클래스만 직접 실행한다. 비밀번호를 명령행 인수로 받지 않아
 * 셸 명령 기록에 평문이 남지 않으며, 두 번 입력한 값이 같을 때만 해시를 출력한다.</p>
 */
public final class BCryptPasswordHashGenerator {

    private BCryptPasswordHashGenerator() {
    }

    /**
     * 비밀번호를 숨김 입력으로 받아 애플리케이션과 같은 BCrypt 형식의 해시를 출력한다.
     *
     * @param args 사용하지 않음
     */
    public static void main(String[] args) {
        // 평문이 명령행 기록에 남지 않도록 비밀번호와 확인값을 숨김 입력으로 받는다.
        char[] password = readPassword("Password");
        char[] passwordConfirmation = readPassword("Password again");

        try {
            // 입력값을 검증한 뒤 애플리케이션과 같은 BCrypt 형식으로 변환한다.
            validatePassword(password, passwordConfirmation);

            BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
            String passwordHash = passwordEncoder.encode(CharBuffer.wrap(password));
            System.out.println(passwordHash);
        } finally {
            // 해시 생성이 끝나면 메모리에 남은 평문 비밀번호를 지운다.
            Arrays.fill(password, '\0');
            Arrays.fill(passwordConfirmation, '\0');
        }
    }

    /** 터미널에서는 숨김 입력을 사용하고, IDE 실행에서는 비밀번호 입력창을 띄운다. */
    private static char[] readPassword(String message) {
        Console console = System.console();
        if (console != null) {
            char[] password = console.readPassword("%s: ", message);
            if (password == null) {
                throw new IllegalStateException("비밀번호 입력이 취소되었습니다.");
            }
            return password;
        }

        JPasswordField passwordField = new JPasswordField();
        int result = JOptionPane.showConfirmDialog(
                null,
                passwordField,
                message,
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) {
            throw new IllegalStateException("비밀번호 입력이 취소되었습니다.");
        }
        return passwordField.getPassword();
    }

    /** 입력값이 비어 있지 않고 확인용 비밀번호와 같은지 검사한다. */
    private static void validatePassword(char[] password, char[] passwordConfirmation) {
        if (password.length == 0) {
            throw new IllegalArgumentException("비밀번호는 비어 있을 수 없습니다.");
        }
        if (!Arrays.equals(password, passwordConfirmation)) {
            throw new IllegalArgumentException("입력한 비밀번호가 서로 다릅니다.");
        }
    }
}
