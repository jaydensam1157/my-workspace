package com.user.management.controller;

import java.util.ArrayList;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.user.management.model.Student;



@RestController
public class ManagementController {

    ArrayList<Student> students = new ArrayList<>();
    @GetMapping("/health")
    public String healthCheck() {
        return "Application is running!";
    }

    @GetMapping ("/status")
    public String statusCheck() {
        return "Application is healthy!";
    }

    @GetMapping ("/info")
    public String infoCheck() {
        return "Application information: User Management System v1.0";
    }

    @GetMapping ("/version")
    public String versionCheck() {
        return "Application version: 1.0.0";
    }

    @PostMapping("/createUser")
    public String createUser(@RequestBody Student student) {
        System.out.println("Received student data: " + student.getName());
        students.add(student);
        return "User created successfully!" + "Number of students: " + students.size();
    }

    @PutMapping ("/updateUser")
    public String updateUser(@RequestBody Student student) {
        for (Student s : students) {
            if (s.getEmail().equals(student.getEmail())) {
                s.setName(student.getName());
                s.setMobile(student.getMobile());
                return "User updated successfully!";
            }
        }
        return "User not found!";
    }
    
    @GetMapping ("/getUser/{email}")
    public String getUser(@PathVariable String email) {
        for (Student s : students) {
            if (s.getEmail().equals(email)) {
                return s.toString();
            }
        }
        return "Student not found!";
    }

    @DeleteMapping ("/deleteUser/{email}")
    public String deleteUser(@PathVariable String email) {
        for (Student s : students) {
            if (s.getEmail().equals(email)) {
                students.remove(s);
                return "User deleted successfully!";
            }
        }
        return "User not found!";
    }
}   