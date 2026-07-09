package com.hddcloud.backend.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.util.List;
import org.junit.jupiter.api.Test;

class NetworkMonitorTest {

    @Test
    void online_andCollectsSiteLocalAddress_whenActiveNonLoopbackInterfaceHasOne() throws Exception {
        InetAddress lan = InetAddress.getByName("192.168.1.10");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(true, false, false, List.of(lan)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isTrue();
        assertThat(status.hostAddresses()).containsExactly("192.168.1.10");
    }

    @Test
    void offline_whenAllInterfacesAreLoopback() throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(true, true, false, List.of(loopback)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isFalse();
        assertThat(status.hostAddresses()).isEmpty();
    }

    @Test
    void offline_whenInterfaceIsNotUp() throws Exception {
        InetAddress lan = InetAddress.getByName("192.168.1.10");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(false, false, false, List.of(lan)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isFalse();
        assertThat(status.hostAddresses()).isEmpty();
    }

    @Test
    void offline_whenQualifyingInterfaceIsVirtual() throws Exception {
        InetAddress lan = InetAddress.getByName("192.168.1.10");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(true, false, true, List.of(lan)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isFalse();
        assertThat(status.hostAddresses()).isEmpty();
    }

    @Test
    void offline_whenOnlyAddressIsLinkLocal() throws Exception {
        InetAddress linkLocal = InetAddress.getByName("169.254.1.1");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(true, false, false, List.of(linkLocal)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isFalse();
        assertThat(status.hostAddresses()).isEmpty();
    }

    @Test
    void online_butHostAddressesEmpty_whenOnlyAddressIsPublicIpv4() throws Exception {
        InetAddress publicAddress = InetAddress.getByName("8.8.8.8");
        NetworkMonitor monitor = monitorWith(new NetworkInterfaceSnapshot(true, false, false, List.of(publicAddress)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isTrue();
        assertThat(status.hostAddresses()).isEmpty();
    }

    @Test
    void collectsAddresses_fromMultipleQualifyingInterfaces() throws Exception {
        InetAddress first = InetAddress.getByName("192.168.1.10");
        InetAddress second = InetAddress.getByName("10.0.0.5");
        NetworkMonitor monitor = monitorWith(
                new NetworkInterfaceSnapshot(true, false, false, List.of(first)),
                new NetworkInterfaceSnapshot(true, false, false, List.of(second)));

        NetworkStatus status = monitor.check();

        assertThat(status.online()).isTrue();
        assertThat(status.hostAddresses()).containsExactlyInAnyOrder("192.168.1.10", "10.0.0.5");
    }

    private static NetworkMonitor monitorWith(NetworkInterfaceSnapshot... snapshots) {
        return new NetworkMonitor(() -> List.of(snapshots));
    }
}
