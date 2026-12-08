FROM tomcat:9.0.48-jdk11-adoptopenjdk-hotspot
EXPOSE 8080
EXPOSE 8443
COPY /target/bank##2.1.0.12.war /usr/local/tomcat/webapps/
COPY /target/classes/application.properties /usr/local/tomcat/conf/digitalbank.properties
COPY /target/classes/keystore/digisic.p12 /usr/local/tomcat/conf/digisic.p12
COPY /target/classes/server.xml /usr/local/tomcat/conf/server.xml
# server.xml and the app read DIGITALBANK_KEYSTORE_PASSWORD / DIGITALBANK_KEYSTORE from the environment (no default password)
ENV DIGITALBANK_KEYSTORE=/usr/local/tomcat/conf/digisic.p12
# EXIT_ON_INIT_FAILURE: if the HTTPS connector cannot open the keystore, stop Tomcat instead of serving plain HTTP only
ENV CATALINA_OPTS="-Dorg.apache.tomcat.util.digester.PROPERTY_SOURCE=org.apache.tomcat.util.digester.EnvironmentPropertySource -Dorg.apache.catalina.startup.EXIT_ON_INIT_FAILURE=true"
HEALTHCHECK CMD curl -fail http://localhost:8080/bank/api/v1/health || exit 1
