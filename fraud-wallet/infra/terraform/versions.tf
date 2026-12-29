terraform {
  required_version = ">= 1.9"
  required_providers {
    azurerm = {
      source  = "hashicorp/azurerm"
      version = "~> 4.0"
    }
  }
  # State is kept in Azure Storage, which locks it while someone is applying.
  # The values are passed in by infra/env.sh.
  backend "azurerm" {}
}

provider "azurerm" {
  features {}
}
