import header_img from './header_img.png'
import group_profiles from './group_profiles.png'
import appointment_img from './appointment_img.png'
import about_image from './about_image.png'
import contact_image from './contact_image.png'
import arrow_icon from './arrow_icon.svg'
import verified_icon from './verified_icon.svg'
import info_icon from './info_icon.svg'
import dropdown_icon from './dropdown_icon.svg'
import menu_icon from './menu_icon.svg'
import cross_icon from './cross_icon.png'
import profile_pic from './profile_pic.png'
import General_physician from './General_physician.svg'
import Gynecologist from './Gynecologist.svg'
import Dermatologist from './Dermatologist.svg'
import Pediatricians from './Pediatricians.svg'
import Neurologist from './Neurologist.svg'
import Gastroenterologist from './Gastroenterologist.svg'

export const assets = {
  header_img, group_profiles, appointment_img, about_image, contact_image, arrow_icon, verified_icon,
  info_icon, dropdown_icon, menu_icon, cross_icon, profile_pic,
}

export const specialtyIcons: Record<string, string> = {
  'General physician': General_physician,
  Gynecologist,
  Dermatologist,
  Pediatrician: Pediatricians,
  Neurologist,
  Gastroenterologist,
}
