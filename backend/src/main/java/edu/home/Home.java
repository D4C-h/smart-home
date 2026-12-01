package edu.home;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication @EnableScheduling
public class Home {
    public static void main(String[] args) { SpringApplication.run(Home.class,args); }
}
