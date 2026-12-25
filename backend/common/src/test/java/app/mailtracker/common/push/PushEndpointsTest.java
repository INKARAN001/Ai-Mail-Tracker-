package app.mailtracker.common.push;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushEndpointsTest {

    @Test
    void theBrowsersPushServicesAreAllowed() {
        assertThat(PushEndpoints.allowed("https://fcm.googleapis.com/fcm/send/abc:def")).isTrue();
        assertThat(PushEndpoints.allowed("https://updates.push.services.mozilla.com/wpush/v2/gAAA")).isTrue();
        assertThat(PushEndpoints.allowed("https://web.push.apple.com/QGuQ")).isTrue();
        assertThat(PushEndpoints.allowed("https://wns2-par02p.notify.windows.com/w/?token=x")).isTrue();
    }

    @Test
    void anythingElseIsRefused() {
        assertThat(PushEndpoints.allowed("http://fcm.googleapis.com/fcm/send/abc")).isFalse();       // not https
        assertThat(PushEndpoints.allowed("https://169.254.169.254/computeMetadata/v1/")).isFalse();  // cloud metadata
        assertThat(PushEndpoints.allowed("https://localhost/x")).isFalse();
        assertThat(PushEndpoints.allowed("https://fcm.googleapis.com.evil.example/x")).isFalse();
        assertThat(PushEndpoints.allowed("https://evilpush.apple.com.example/x")).isFalse();
        assertThat(PushEndpoints.allowed("https://user@fcm.googleapis.com/x")).isFalse();
        assertThat(PushEndpoints.allowed("https://fcm.googleapis.com:8443/x")).isFalse();
        assertThat(PushEndpoints.allowed("not a url")).isFalse();
        assertThat(PushEndpoints.allowed(null)).isFalse();
    }
}
