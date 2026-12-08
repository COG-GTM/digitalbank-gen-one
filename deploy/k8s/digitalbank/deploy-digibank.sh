#!/bin/bash 

echo "`date +%c` [INFO]: ############# Starting Digital Bank Deployment #############"
echo " "

displayComponents() {
   echo " "
   kubectl get cm,pods,deploy,svc,ingress -n digibank
   sleep $1 
}

deployApps () {

    kubectl apply -f digibank-namespace.yml
    sleep 2
    # Secrets are never committed. Create them out of band before deploying, e.g.
    #   kubectl -n digibank create secret generic digitalbank-secrets \
    #     --from-literal=keystore-password="$DIGITALBANK_KEYSTORE_PASSWORD" \
    #     --from-literal=jwt-secret="$DIGITALBANK_JWT_SECRET" \
    #     --from-literal=obp-consumer-key="$DIGITALBANK_OBP_CONSUMER_KEY"
    if ! kubectl -n digibank get secret digitalbank-secrets >/dev/null 2>&1; then
        echo "`date +%c` [ERROR]: secret digibank/digitalbank-secrets is missing (keystore-password required)"
        exit 1
    fi
    kubectl apply -f deployment-broker.yml
    sleep 3
    kubectl apply -f deployment-credit.yml
    sleep 3
    kubectl apply -f deployment-bank.yml
    sleep 3
    kubectl apply -f deployment-bank-route.yml
    sleep 3
}


# Starting to delete everything in creating All components again 
displayComponents 3
deployApps
displayComponents 2

echo " "
echo "`date +%c` [INFO]: ############# DONE....Digital Bank Up & Running #############"  