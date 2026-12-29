##
# Build Stage
#
# Maven's downloads go into the image layers. A layer comes back from a build
# cache on a machine that has never built this image. A cache mount does not,
# and a step that reruns there downloads everything again.
#
FROM maven:3-eclipse-temurin-21 AS build

RUN --mount=target=/var/lib/apt/lists,type=cache,sharing=locked \
    --mount=target=/var/cache/apt,type=cache,sharing=locked \
    rm -f /etc/apt/apt.conf.d/docker-clean \
    && sed -i 's|http://archive.ubuntu.com|http://azure.archive.ubuntu.com|g; s|http://security.ubuntu.com|http://azure.archive.ubuntu.com|g' \
        /etc/apt/sources.list /etc/apt/sources.list.d/*.list 2>/dev/null || true \
    && apt-get -o Acquire::Retries=5 -o Acquire::http::Timeout=60 \
        --allow-releaseinfo-change -y update \
    && apt-get -o Acquire::Retries=5 -o Acquire::http::Timeout=60 \
        -y --no-install-recommends install \
        git


##
# Build DataExport
#
COPY ./dataexport /build/dataexport
RUN mvn -B -f /build/dataexport/pom.xml clean install -DskipTests

##
# Build the module contracts (openelis-spi, openelis-module-api), which the WAR depends on
#
COPY ./module-contracts /build/module-contracts
RUN mvn -B -f /build/module-contracts/pom.xml clean install -DskipTests

##
# Build the Project
#
# The build runs twice. The first run has only the pom, so every dependency and
# plugin lands in a layer that changes only when the pom does. It is the build
# itself and not dependency:go-offline, because plugins fetch more when they
# run than that goal can see. The second run compiles the source.
#
WORKDIR /build
ARG SKIP_SPOTLESS="false"

COPY ./pom.xml /build/pom.xml
RUN mvn -B clean install -Dmaven.test.skip=true -DskipITs=true -Dspotless.check.skip=${SKIP_SPOTLESS}

COPY ./src /build/src
# The interface's translation catalogue, packaged into the WAR for the reports
# that print their labels from it (see the pom's ui-languages resource).
COPY ./frontend/src/languages /build/frontend/src/languages
RUN mvn -B clean install -Dmaven.test.skip=true -DskipITs=true -Dspotless.check.skip=${SKIP_SPOTLESS}

##
# Tomcat's client certificate trust manager (see tomcat/oe_server.xml)
#
FROM maven:3-eclipse-temurin-21 AS tomcat-lib
COPY ./tomcat/client-certificates /build/client-certificates
RUN mkdir -p /build/classes \
    && javac --release 21 -d /build/classes $(find /build/client-certificates -name '*.java') \
    && jar cf /build/openelis-client-certificates.jar -C /build/classes .

##
# Run Stage
#
FROM tomcat:10-jre21

COPY --from=tomcat-lib /build/openelis-client-certificates.jar /usr/local/tomcat/lib/


#Clean out unneccessary files from tomcat (especially pre-existing applications) 
RUN rm -rf /usr/local/tomcat/webapps/* \ 
    /usr/local/tomcat/conf/Catalina/localhost/manager.xml

#Deploy the war into tomcat image and point root to it
COPY install/tomcat-resources/ROOT.war /usr/local/tomcat/webapps/ROOT.war
COPY --from=build /build/target/OpenELIS-Global.war /usr/local/tomcat/webapps/OpenELIS-Global.war

#rewrite cataline.properties with our catalina.properties so it contains:
#    org.apache.catalina.STRICT_SERVLET_COMPLIANCE=true
#    org.apache.catalina.connector.RECYCLE_FACADES=true
#    org.apache.catalina.connector.CoyoteAdapter.ALLOW_BACKSLASH=false
#    org.apache.tomcat.util.buf.UDecoder.ALLOW_ENCODED_SLASH=false
#    org.apache.coyote.USE_CUSTOM_STATUS_MSG_IN_HEADER=false
COPY install/tomcat-resources/catalina.properties /usr/local/tomcat/conf/catalina.properties
COPY tomcat/runtime-credentials.properties /tmp/runtime-credentials.properties
RUN cat /tmp/runtime-credentials.properties >> /usr/local/tomcat/conf/catalina.properties && rm /tmp/runtime-credentials.properties
COPY install/tomcat-resources/logging.properties /usr/local/tomcat/conf/logging.properties

#replace ServerInfo.properties with a less informative one
RUN mkdir -p /usr/local/tomcat/lib/org/apache/catalina/util
COPY install/tomcat-resources/ServerInfo.properties /usr/local/tomcat/lib/org/apache/catalina/util/ServerInfo.properties 

#restrict files
#GID AND UID must be kept the same as setupTomcat.sh (if using default certificate group)
RUN groupadd tomcat; \
    groupadd tomcat-ssl-cert -g 8443; \ 
    useradd -M -s /bin/bash -u 8443 tomcat_admin; \
    usermod -a -G tomcat,tomcat-ssl-cert tomcat_admin; \
    chown -R tomcat_admin:tomcat $CATALINA_HOME; \
    chmod g-w,o-rwx $CATALINA_HOME; \
    chmod g-w,o-rwx $CATALINA_HOME/conf; \
    chmod o-rwx $CATALINA_HOME/logs; \
    chmod o-rwx $CATALINA_HOME/temp; \
    chmod g-w,o-rwx $CATALINA_HOME/bin; \
    chmod g-w,o-rwx $CATALINA_HOME/webapps; \
    chmod 770 $CATALINA_HOME/conf/catalina.policy; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/catalina.properties; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/context.xml; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/logging.properties; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/server.xml; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/tomcat-users.xml; \
    chmod g-w,o-rwx $CATALINA_HOME/conf/web.xml; \
    mkdir -p /var/lib/openelis-global/logs/; \
    chown -R tomcat_admin:tomcat /var/lib/openelis-global/logs/;\
    mkdir -p /var/lib/openelis-global/properties/; \
    chown -R tomcat_admin:tomcat /var/lib/openelis-global/properties/; \
    mkdir -p /var/lib/openelis-global/configuration/; \
    chown -R tomcat_admin:tomcat /var/lib/openelis-global/configuration/; \
    mkdir -p /var/lib/openelis-global/modules/ /var/lib/openelis-global/modules-config/ \
        /var/lib/openelis-global/modules-data/ /var/lib/openelis-global/modules-cache/; \
    chown -R tomcat_admin:tomcat /var/lib/openelis-global/modules/ /var/lib/openelis-global/modules-config/ \
        /var/lib/openelis-global/modules-data/ /var/lib/openelis-global/modules-cache/;


COPY install/openelis_healthcheck.sh /healthcheck.sh
RUN chown tomcat_admin:tomcat /healthcheck.sh; \
    chmod 770 /healthcheck.sh;  

COPY install/docker-entrypoint.sh /docker-entrypoint.sh
RUN chown tomcat_admin:tomcat /docker-entrypoint.sh; \
    chmod 770 /docker-entrypoint.sh;

COPY ./tomcat/oe_server.xml /usr/local/tomcat/conf/server.xml    
USER root

ENTRYPOINT [ "/docker-entrypoint.sh" ]
