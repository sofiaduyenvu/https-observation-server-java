package com.o3.server;

import com.sun.net.httpserver.BasicAuthenticator;
import org.apache.commons.codec.digest.Crypt;
import java.util.Hashtable;
import java.util.Map;

public class UserAuthenticator extends BasicAuthenticator {

    private final Map<String, User> users = new Hashtable<>();

    public UserAuthenticator() {
        super("datarecord");
    }

    @Override
    public boolean checkCredentials(String username, String password) {
        if (!users.containsKey(username))
            return false;
        String hashedPassword = users.get(username).getPassword();
        return hashedPassword.equals(Crypt.crypt(password, hashedPassword));
    }

    public boolean addUser(String username, String password, String email, String nickname) {
        if (users.containsKey(username))
            return false;
        String hashedPassword = Crypt.crypt(password); // hash + salted
        users.put(username, new User(username, hashedPassword, email, nickname));
        return true;
    }

    public User getUser(String username) {
        return users.get(username);
    }
}