package edu.home.services;

import edu.home.data.AccountMapper;
import edu.home.data.AccountMapper.Account;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import static edu.home.core.Validation.require;

@Service
public class Accounts {
    private static final int ITERATIONS = 600_000;
    private final SecureRandom random = new SecureRandom();
    private final AccountMapper mapper;
    private final String invite;

    public Accounts(AccountMapper mapper, @Value("${SMART_HOME_INVITE_CODE:}") String invite) {
        this.mapper = mapper;
        this.invite = invite;
    }

    public List<String> members() {
        var names=new ArrayList<String>();
        for(String name:List.of("admin","member")){
            String password=System.getenv("SMART_HOME_"+name.toUpperCase(Locale.ROOT)+"_PASSWORD");
            if(password!=null&&!password.isBlank())names.add(name);
        }
        names.addAll(mapper.usernames());
        return names;
    }

    public boolean needsInvite() { return !invite.isBlank(); }

    public String register(String username, String password, String code) {
        require(!needsInvite() || matches(invite, code), "家庭邀请码不正确");
        return create(username,password,"member");
    }

    public boolean isAdmin(String name) {
        return "admin".equals(name) || mapper.granted(name)>0;
    }

    public String role(String name) { return isAdmin(name) ? "admin" : "member"; }

    @org.springframework.transaction.annotation.Transactional
    public void changeRole(String actor,String target,String role) {
        require(!target.equals("admin") && !target.equals(actor),"不能修改自己或内置管理员的权限");
        require(members().contains(target),"家庭成员不存在");
        require("admin".equals(role)||"member".equals(role),"角色无效");
        if ("member".equals(role)) mapper.revoke(target);
        else if (!isAdmin(target)) mapper.grant(target);
    }

    @org.springframework.transaction.annotation.Transactional
    public String create(String username,String password,String role) {
        require("admin".equals(role)||"member".equals(role),"角色无效");
        String name = username.strip().toLowerCase(Locale.ROOT);
        require(name.matches("[a-z0-9_一-龥]{2,24}"), "账号限 2～24 个汉字、英文字母、数字或下划线");
        require(password.length() >= 8 && password.length() <= 128 && !password.isBlank(), "密码需为 8～128 位，不能全为空格");
        if (name.equals("admin") || name.equals("member")) throw taken();
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        var encoder = Base64.getEncoder();
        var account = new Account(name, encoder.encodeToString(salt),
            encoder.encodeToString(derive(password, salt, ITERATIONS)), ITERATIONS);
        try { mapper.insert(account); if ("admin".equals(role)) mapper.grant(name); }
        catch (DuplicateKeyException duplicate) { throw taken(); }
        return name;
    }

    public String authenticate(String username, String password) {
        String name = username.strip().toLowerCase(Locale.ROOT);
        if (name.equals("admin") || name.equals("member")) {
            if (matches(System.getenv("SMART_HOME_"+name.toUpperCase(Locale.ROOT)+"_PASSWORD"), password)) return name;
        } else if (name.matches("[a-z0-9_一-龥]{2,24}") && password.length() <= 128) {
            Account account = mapper.find(name);
            if (account != null) {
                var decoder = Base64.getDecoder();
                byte[] hash = derive(password, decoder.decode(account.salt()), account.iterations());
                if (MessageDigest.isEqual(decoder.decode(account.hash()), hash)) return account.username();
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码错误");
    }

    private static boolean matches(String expected, String supplied) {
        return expected != null && !expected.isBlank() && MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }

    private static ResponseStatusException taken() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "账号已被使用，请换一个或直接登录");
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
        finally { spec.clearPassword(); }
    }
}
