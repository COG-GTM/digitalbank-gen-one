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
    # Secrets are never committed. Create them out of band from files (values stay out of process arguments), e.g.
    #   kubectl -n digibank create secret generic digitalbank-secrets \
    #     --from-file=keystore-password=./keystore-password.txt \
    #     --from-file=jwt-secret=./jwt-secret.txt \
    #     --from-file=obp-consumer-key=./obp-consumer-key.txt
    if [ -z "$(kubectl -n digibank get secret digitalbank-secrets -o jsonpath='{.data.keystore-password}' 2>/dev/null)" ]; then
        echo "`date +%c` [ERROR]: secret digibank/digitalbank-secrets with key keystore-password is required"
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