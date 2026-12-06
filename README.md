# HTTPS Observation Server (Java)

Course project, Programming 3, University of Oulu (2026)

A multi-user HTTPS server in Java for storing and sharing astronomical observation records.

## Features
- User registration (JSON, input validation, proper HTTP status codes)
- HTTP Basic authentication with salted, hashed passwords
- HTTPS using a keystore passed as a command-line argument
- Observation records (target body, epoch, orbital elements or state vector, observatory), with editing and update reasons
- Collections of records, created inside database transactions
- SQLite persistence (users, messages, collections)

## Tech
Java, Maven, SQLite (JDBC), org.json, JUnit

## Run
Build with Maven, then run the `Server` class with two arguments: the path to a keystore and its password. You need your own keystore; the one used in the course is not included.

Built following the course's weekly exercise specifications.
