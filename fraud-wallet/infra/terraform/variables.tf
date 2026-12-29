variable "location" {
  type    = string
  default = "belgiumcentral"
}

variable "vm_size" {
  type    = string
  default = "Standard_D4s_v4" # 4 vCPU, 16 GB: enough for staging and prod
}

variable "admin_ip" {
  type        = string
  description = "Your public IP. Only this address may use SSH and the Kubernetes API."
}

variable "ssh_public_key" {
  type = string
}
