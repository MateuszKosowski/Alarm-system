package pl.schoolalarm.backend.controller;

import org.springframework.mock.web.MockHttpSession;

record MfaEnrollment(MockHttpSession session, String secret) {}
