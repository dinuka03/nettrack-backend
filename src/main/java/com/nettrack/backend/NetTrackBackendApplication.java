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
				DesktopLauncherSupport.notifyRunningInstance(port);
				return;
			}
			// Detect mini-bar-only mode before Spring starts so onApplicationReady can read it.
			DesktopLauncherSupport.miniBarOnlyMode = DesktopLauncherSupport.isMiniBarOnlyMode(args);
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
