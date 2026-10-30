package com.cappielloantonio.tempo.subsonic;

import com.cappielloantonio.tempo.subsonic.utils.StringUtil;

import java.util.UUID;

public class SubsonicPreferences {
    private String serverUrl;
    private String username;
    private String clientName = "Tempo";
    private SubsonicAuthentication authentication;

    public String getServerUrl() {
        return serverUrl;
    }

    public String getUsername() {
        return username;
    }

    public String getClientName() {
        return clientName;
    }

    public SubsonicAuthentication getAuthentication() {
        return authentication;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public void setClientName(String clientName) {
        this.clientName = clientName;
    }

    /** A stored token and salt win; otherwise a fresh token is made from the password. */
    public void setAuthentication(String password, String token, String salt) {
        if (token != null && salt != null) {
            this.authentication = new SubsonicAuthentication(token, salt);
        } else if (password != null) {
            this.authentication = new SubsonicAuthentication(password);
        }
    }

    public static class SubsonicAuthentication {
        private String salt;
        private String token;

        public SubsonicAuthentication(String password) {
            update(password);
        }

        public SubsonicAuthentication(String token, String salt) {
            this.token = token;
            this.salt = salt;
        }

        public String getSalt() {
            return salt;
        }

        public String getToken() {
            return token;
        }

        void update(String password) {
            this.salt = UUID.randomUUID().toString();
            this.token = StringUtil.tokenize(password + salt);
        }
    }
}
