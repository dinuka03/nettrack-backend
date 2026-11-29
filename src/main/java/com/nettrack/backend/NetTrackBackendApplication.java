package com.nettrack.backend;

import com.nettrack.backend.desktop.DesktopLauncherSupport;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;

@SpringBootApplication
public class NetTrackBackendApplication {

	public static void main(String[] args) {
		if (DesktopLauncherSupport.isDesktopMode(args)) {
			int port = DesktopLauncherSupport.resolveRequestedPort(args);
			if (DesktopLauncherSupport.isInstanceRunning(port)) {
				DesktopLauncherSupport.openDesktopWindow("http://localhost:" + port);
				return;
			}
			DesktopLauncherSupport.configurePerUserDatabaseIfUnset(args);
			SpringApplication app = new SpringApplication(NetTrackBackendApplication.class);
			app.setHeadless(false);
			app.addListeners((ApplicationListener<ApplicationReadyEvent>) DesktopLauncherSupport::onApplicationReady);
			app.run(args);
			return;
		}
		SpringApplication.run(NetTrackBackendApplication.class, args);
	}

}
