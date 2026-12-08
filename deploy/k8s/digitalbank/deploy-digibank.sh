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
    # Secrets are never committed. Create them out of band from files kept outside this checkout (values stay out of process arguments and git).
    # On a fresh cluster (or after delete-digibank.sh removed the namespace) create the namespace first, e.g.
    #   kubectl apply -f digibank-namespace.yml
    #   kubectl -n digibank create secret generic digitalbank-secrets \
    #     --from-file=keystore-password=$HOME/.kestrel-secrets/keystore-password \
    #     --from-file=jwt-secret=$HOME/.kestrel-secrets/jwt-secret \
    #     --from-file=obp-consumer-key=$HOME/.kestrel-secrets/obp-consumer-key
    # Pipe instead of $(...) so the value never appears in a bash -x trace
    # jwt-secret is required too: pods must share one signing key or tokens fail across pods during rolling updates
    for key in keystore-password jwt-secret; do
        if ! kubectl -n digibank get secret digitalbank-secrets -o jsonpath="{.data.$key}" 2>/dev/null | grep -q .; then
            echo "`date +%c` [ERROR]: secret digibank/digitalbank-secrets with key $key is required (namespace digibank now exists: create the secret as documented in this script, then rerun)"
            exit 1
        fi
    done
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