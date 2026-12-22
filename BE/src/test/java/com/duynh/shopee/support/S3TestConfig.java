package com.duynh.shopee.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Map;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;

import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.profiles.ProfileFile;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Container và cấu hình HTTPS chỉ được import ở test upload. */
@TestConfiguration(proxyBeanMethods = false)
public class S3TestConfig {
    public static final String BUCKET = "shopee-upload-it";
    public static final String PUBLIC_URL = "https://images.example.test/";
    private static final int PORT = 9297;
    private static final long MEMORY = 2L * 1024 * 1024 * 1024;
    private static final Region REGION = Region.US_EAST_1;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String CONFIG_DIR = "/home/emulator/.aws/emulator/9297/";

    @Bean
    GenericContainer<?> s3Emulator() {
        var image = new ImageFromDockerfile().withFileFromClasspath("Dockerfile", "aws-emulator/Dockerfile");
        return new GenericContainer<>(image)
                .withExposedPorts(PORT)
                .withCommand("--telemetry", "off")
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                        .withPortBindings(new PortBinding(Ports.Binding.bindIp("127.0.0.1"), ExposedPort.tcp(PORT)))
                        .withMemory(MEMORY).withMemorySwap(MEMORY))
                .waitingFor(Wait.forLogMessage(".*emulator server information.*\\n", 1));
    }

    @Bean
    EmulatorConnection emulatorConnection(@Qualifier("s3Emulator") GenericContainer<?> emulator)
            throws GeneralSecurityException, IOException {
        URI endpoint = URI.create("https://127.0.0.1:" + emulator.getMappedPort(PORT));
        var profile = emulator.copyFileFromContainer(CONFIG_DIR + "emulator_credentials",
                in -> ProfileFile.builder().type(ProfileFile.Type.CREDENTIALS).content(in).build());
        StaticCredentialsProvider credentials;
        try (var provider = ProfileCredentialsProvider.builder().profileFile(() -> profile).profileName("default").build()) {
            credentials = StaticCredentialsProvider.create(provider.resolveCredentials());
        }

        var certificate = emulator.copyFileFromContainer(CONFIG_DIR + "ca.pem",
                in -> CertificateFactory.getInstance("X.509").generateCertificate(in));
        var keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null);
        keyStore.setCertificateEntry("aws-emulator", certificate);
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(keyStore);
        var sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trust.getTrustManagers(), null);
        var http = HttpClient.newBuilder().sslContext(sslContext).connectTimeout(REQUEST_TIMEOUT).build();
        return new EmulatorConnection(endpoint, credentials, trust, http);
    }

    @Bean
    @Primary
    S3Client emulatorS3Client(EmulatorConnection emulator) {
        return S3Client.builder().endpointOverride(emulator.endpoint()).region(REGION)
                .credentialsProvider(emulator.credentials()).forcePathStyle(true)
                .overrideConfiguration(config -> config.apiCallTimeout(REQUEST_TIMEOUT))
                .httpClientBuilder(Apache5HttpClient.builder().tlsTrustManagersProvider(emulator.trust()::getTrustManagers))
                .build();
    }

    @Bean
    @Primary
    S3Presigner emulatorS3Presigner(EmulatorConnection emulator) {
        return S3Presigner.builder().endpointOverride(emulator.endpoint()).region(REGION)
                .credentialsProvider(emulator.credentials())
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    public record EmulatorConnection(URI endpoint, StaticCredentialsProvider credentials, TrustManagerFactory trust,
            HttpClient http) {
        public int putFile(String uploadUrl, Map<String, String> headers, byte[] content)
                throws IOException, InterruptedException {
            URI target = URI.create(uploadUrl);
            if (!endpoint.resolve("/").equals(target.resolve("/"))) {
                throw new IllegalArgumentException("URL upload phải trỏ tới AWS Emulator của test");
            }
            var request = HttpRequest.newBuilder(target).timeout(REQUEST_TIMEOUT)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(content));
            headers.forEach(request::header);
            return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
