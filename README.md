# Digital Bank (Generation One)

Digital Bank is a sample application that was developed for exploratory purposes to examine development frameworks and techniques. The application is an example online digital banking application with integrations into other services.

## Getting Started

* Using either an Eclipse IDE or IntelliJ, import the source code as an Existing Maven Project. 

## Prerequisites

* Install [Java SDK](https://openjdk.java.net/)
  * [Java SDK 8](https://www.oracle.com/technetwork/java/javase/downloads/jdk8-downloads-2133151.html) - Required only for JUnit tests using CodeSV mock services.
* Install [Apache Maven](https://maven.apache.org/install.html)
* Install [Eclipse IDE](https://www.eclipse.org/ide/), [Spring Tools Suite](https://spring.io/tools) or [IntelliJ](https://www.jetbrains.com/idea/)

## Secrets Configuration

No secret has a committed default. Supply them as environment variables (or a git-ignored `.env` file for Docker Compose):

* `DIGITALBANK_KEYSTORE_PASSWORD` - required for HTTPS (embedded server, Docker image, Docker Compose, Kubernetes). Without it, embedded HTTPS stops at startup.
* `DIGITALBANK_KEYSTORE` - optional absolute path to a rotated keystore (Tomcat and the app resolve relative paths differently) (defaults to the bundled demo keystore `keystore/digisic.p12`, which is public and must be rotated before any non-local use).
* `DIGITALBANK_JWT_SECRET` - API token signing key, at least 32 bytes (e.g. `openssl rand -base64 48`). If unset, a random key is generated at each start (single-instance only; `deploy-digibank.sh` requires it on Kubernetes so all pods share one key).
* `DIGITALBANK_OBP_CONSUMER_KEY` - Open Banking consumer key. The Compose and Kubernetes manifests set the Open Banking flag (`io.digisic.bank.obp.enabled`) off until you supply it (Compose: also set `DIGITALBANK_OBP_ENABLED=true`; Kubernetes: set `IO_DIGISIC_BANK_OBP_ENABLED` and `IO_DIGISIC_BANK_OBP_HOST`).

For local development without the keystore password, run `cd bank && mvn spring-boot:run -Dspring-boot.run.profiles=local` (plain HTTP on http://127.0.0.1:8080/bank). `mvn clean verify` starts the app on HTTPS, so export `DIGITALBANK_KEYSTORE_PASSWORD` first.

## Executing Tests

* JUnit Tests - Execute "mvn clean test"
* Serenity BDD Acceptance Tests - Execute "mvn clean verify"
  * Serenity BDD tests use Cucumber Feature file definitions. 
    * UI Tests are executed using the Selenium Java framework.
    * API Test are executed using the Rest Assured Java framework.
  * Use '-Dcucumber.options="--tags {tag}"' maven command line option to filter test execution based on Feature or Scenario tags defined within the [feature files](src/test/resources/features).

## Packaging

* To create a deployment package, execute "mvn clean package -DbuildNumber={###}"
* To create a new Docker image, update the [Dockerfile](Dockerfile) with the latest build number and then execute "docker build -t {imageName}:{imageTag} ."

## Deployment

Digital Bank can be deployed as a single standalone application service or be deployed and configured to integrate with Digital Credit.

* [WAR Package Deployment](https://dl.bintray.com/digisic/digitalbank/)
  * Apache Tomcat version 8.5 or higher
    * Deployment does not work with Apache Tomcat 7.x
  * Copy the WAR file into an existing Tomcat instance under ${catalina.base}/webapps folder. 
  * (Optional) Copy the digitalbank.properites file into the ${catalina.base}/conf folder. 
    * Use to customize the configuration of the application.
    * The digitalbank.properties file is configured to be a "watched resource" in the deployment context. Any updates to the digitalbank.properties file will automatically trigger Tomcat to recycle the application to pick up the new changes.
  * Start the Tomcat service.
  * A digitalbank.log file will be created within ${catalina.base}/logs.
* [Docker Deployment](https://hub.docker.com/r/digisic/digitalbank)
  * Deploy Digital Bank as a standalone service.
* [Docker Compose Deployment](docker-compose)
  * Deploy Digital Bank as a full stack to enable all services.
  * Use 'docker-compose -f [DOCKER_COMPOSE_FILE_NAME]'.
  * Set `DIGITALBANK_KEYSTORE_PASSWORD` (required) and optionally `DIGITALBANK_JWT_SECRET` / `DIGITALBANK_OBP_CONSUMER_KEY` in the shell or a git-ignored `.env` file first (see [Secrets Configuration](#secrets-configuration)).
  * When upgrading, a `digitalbank` volume created by an older image keeps the old `server.xml` (with its committed keystore password). Refresh only that file so your `digitalbank.properties` overrides survive: pull the new image first (`docker-compose -f [DOCKER_COMPOSE_FILE_NAME] pull bank`), then `docker run --rm -v <project>_digitalbank:/conf digisic/digitalbank:latest cp /usr/local/tomcat/conf/server.xml /conf/server.xml`. In the volume's `digitalbank.properties`, replace the `server.ssl.key-store` and `server.ssl.key-store-password` lines with the new image's `${DIGITALBANK_KEYSTORE:...}` / `${DIGITALBANK_KEYSTORE_PASSWORD}` lines. Do not use `docker-compose down -v`, which also deletes the database volumes.
    * [H2 In-Memory Database Deployment](docker-compose/docker-compose-h2.yml)
    * [MS SQL Server Database Deployment](docker-compose/docker-compose-mssql.yml)
    * [MySQL Database Deployment](docker-compose/docker-compose-mysql.yml)
    * [PostgreSQL Database Deployment](docker-compose/docker-compose-postgres.yml)

## Interfaces

* Web Interface @ https://{hostname}:{port}/bank
  * Sample user data is created when the application is started. User credentials for these users are as follows:
    * jsmith@demo.io/Demo123!
    * nsmith@demo.io/Demo123!
* Swagger UI @ https://{hostname}:{port}/bank/swagger-ui.html
  * The API Admin user credentials are as follows:
    * admin@demo.io/Demo123!

## Built With

* [Sufee Admin Dashboard](https://github.com/rockmantic2018/sufee-admin-dashboard-master) - A HTML5 Dashboard Template
* [Spring Boot](https://spring.io/projects/spring-boot) - Application Framework
* [Thymeleaf](https://www.thymeleaf.org/) - Server-Side Java Template
* [Swagger](https://swagger.io/) - API Documentation
* [Apache Maven](https://maven.apache.org/) - Software Project Management
* [Apache Tomcat](http://tomcat.apache.org/) - Application Server / Servlet Engine
* [Apache Artemis](https://activemq.apache.org/components/artemis/) - Messaging Broker
* [H2 Database Engine](https://www.h2database.com/html/main.html) - In-Memory Database
* [MS SQL Server Database Engine](https://www.microsoft.com/en-us/sql-server/default.aspx) - Microsoft SQL Server
* [MySQL Database Engine](https://www.mysql.com/) - MySQL 
* [PostgreSQL Database Engine](https://www.postgresql.org/) - PostgreSQL
* [Serenity BDD](http://www.thucydides.info/#/) - Acceptance Testing Framework
* [JUnit 5](https://junit.org/junit5/) - Unit Testing Framework
* [CodeSV](http://codesv.io/) - Unit Testing with Mock Services
* [BlazeMeter](https://www.blazemeter.com/) - Functional / Performance API & UI Testing Services


## Authors

[Mark Asbury](https://github.com/asburymr)

See the additional list of [contributors](https://github.com/digisic/Digital-Bank/graphs/contributors) who participated in this project.

## License

This project is licensed under the MIT License - see the [LICENSE.md](LICENSE.md) file for details
