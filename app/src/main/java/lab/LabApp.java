package lab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator;

// Beans are named with their package, so two modules can both have a class called Calls.
@SpringBootApplication(nameGenerator = FullyQualifiedAnnotationBeanNameGenerator.class)
public class LabApp {
    public static void main(String[] args) {
        SpringApplication.run(LabApp.class, args);
    }
}
