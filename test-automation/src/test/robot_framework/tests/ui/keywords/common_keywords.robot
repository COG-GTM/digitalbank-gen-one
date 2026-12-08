*** Setting ***
Library              SeleniumLibrary

*** Variable ***
${C_ROOT_URL}    https://${C_SERVER}:${C_PORT}    # Root URL for application
${C_SERVER}      localhost                       # Hostname for test environment
${C_PORT}        8443                            # HTTPS port; plaintext 8080 redirects here
${C_BROWSER}     Firefox                         # Browser for Selenium test execution
${C_DELAY}       0                               # Browser test execution speed delay

*** Keyword ***