import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Helper for the isolated dev database. Never accepts a password argument. */
class HashDemoPassword {
    public static void main(String[] args) {
        String password = System.getenv("DEMO_PASSWORD");
        if (password == null || password.length() < 10) {
            throw new IllegalArgumentException("Set DEMO_PASSWORD to at least 10 characters.");
        }
        System.out.print(new BCryptPasswordEncoder().encode(password));
    }
}
